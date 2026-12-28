package com.feijimiao.xianyuassistant.service.claude.tool;

import com.feijimiao.xianyuassistant.entity.bo.ClaudeToolCallResult;
import com.feijimiao.xianyuassistant.entity.bo.ToolExecutionContext;
import com.feijimiao.xianyuassistant.service.claude.ToolExecutor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class WebSearchTool implements ToolExecutor {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public WebSearchTool(OkHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public String name() { return "web_search"; }

    @Override
    public ClaudeToolCallResult execute(Map<String, Object> args, ToolExecutionContext ctx) {
        String query = args.containsKey("query") ? String.valueOf(args.get("query")) : null;
        if (query == null || query.isBlank()) {
            return result(false, null, "参数 query 不能为空");
        }

        try {
            // 从 toolConfig JSON 中解析 endpoint 和 api_key
            String endpoint = extractConfig(ctx.getToolConfig(), "search_endpoint");
            if (endpoint == null || endpoint.isBlank() || endpoint.contains("{")) {
                return result(false, null, "未配置 search_endpoint，请在技能配置中设置第三方搜索 API 地址");
            }

            int maxResults = 5;
            if (args.containsKey("top_k") || args.containsKey("max_results")) {
                Object mr = args.containsKey("top_k") ? args.get("top_k") : args.get("max_results");
                maxResults = ((Number) mr).intValue();
            }

            // 构造请求
            Map<String, Object> reqBody = new HashMap<>();
            reqBody.put("query", query);
            reqBody.put("max_results", maxResults);
            // 尝试包含 api_key（如果有）
            String apiKey = extractConfig(ctx.getToolConfig(), "search_api_key");
            if (apiKey != null && !apiKey.contains("{")) {
                reqBody.put("api_key", apiKey);
            }

            RequestBody body = RequestBody.create(
                    objectMapper.writeValueAsString(reqBody), JSON);

            Request request = new Request.Builder()
                    .url(endpoint)
                    .post(body)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Accept", "application/json")
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    return result(false, null, "搜索请求失败: HTTP " + response.code());
                }

                String respBody = response.body() != null ? response.body().string() : "";
                List<Map<String, String>> results = parseSearchResults(respBody, maxResults);

                String data = objectMapper.writeValueAsString(results);
                String summary = "找到 " + results.size() + " 条结果";
                return result(true, data, summary);
            }

        } catch (Exception e) {
            log.warn("[WebSearchTool] 搜索失败: {}", e.getMessage());
            return result(false, null, "搜索失败: " + e.getMessage());
        }
    }

    private List<Map<String, String>> parseSearchResults(String json, int maxResults) throws Exception {
        List<Map<String, String>> results = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(json);
            // 兼容多种格式
            JsonNode items = root.has("results") ? root.get("results")
                    : root.has("data") ? root.get("data")
                    : root.isArray() ? root
                    : root.get("answer");

            if (items != null && items.isArray()) {
                int count = 0;
                for (JsonNode item : items) {
                    if (count >= maxResults) break;
                    Map<String, String> r = new LinkedHashMap<>();
                    r.put("title", safeText(item, "title"));
                    r.put("url", safeText(item, "url"));
                    r.put("snippet", truncate(safeText(item, "content") + " " + safeText(item, "snippet") + " " + safeText(item, "description"), 500));
                    results.add(r);
                    count++;
                }
            }
        } catch (Exception e) {
            // 解析失败，返回原文
            Map<String, String> r = new LinkedHashMap<>();
            r.put("raw", truncate(json, 1000));
            results.add(r);
        }
        return results;
    }

    private String safeText(JsonNode node, String field) {
        JsonNode n = node.get(field);
        return n != null && !n.isNull() ? n.asText().trim() : "";
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        s = s.trim().replaceAll("\\s+", " ");
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }

    private String extractConfig(String toolConfigJson, String key) {
        if (toolConfigJson == null || toolConfigJson.isBlank()) return null;
        try {
            JsonNode node = objectMapper.readTree(toolConfigJson);
            JsonNode val = node.get(key);
            return val != null && !val.isNull() ? val.asText() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private ClaudeToolCallResult result(boolean ok, String data, String summary) {
        return ClaudeToolCallResult.builder()
                .ok(ok).data(data).summary(summary)
                .error(ok ? null : summary).build();
    }
}
