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

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

@Slf4j
@Component
public class ImageGenTool implements ToolExecutor {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public ImageGenTool(OkHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public String name() { return "image_gen"; }

    @Override
    public ClaudeToolCallResult execute(Map<String, Object> args, ToolExecutionContext ctx) {
        String prompt = args.containsKey("prompt") ? String.valueOf(args.get("prompt")) : null;
        if (prompt == null || prompt.isBlank()) {
            return result(false, null, "参数 prompt 不能为空");
        }

        try {
            String endpoint = extractConfig(ctx.getToolConfig(), "image_gen_endpoint");
            if (endpoint == null || endpoint.isBlank() || endpoint.contains("{")) {
                return result(false, null, "未配置 image_gen_endpoint，请在技能配置中设置图片生成 API 地址");
            }

            // 构造 OpenAI 兼容请求
            Map<String, Object> reqBody = new LinkedHashMap<>();
            reqBody.put("prompt", prompt);
            reqBody.put("n", 1);
            reqBody.put("size", "1024x1024");
            String model = extractConfig(ctx.getToolConfig(), "image_model");
            if (model != null && !model.contains("{")) {
                reqBody.put("model", model);
            }

            // 尝试加入 api_key
            Headers.Builder headersBuilder = new Headers.Builder()
                    .add("Content-Type", "application/json")
                    .add("Accept", "application/json");
            String apiKey = extractConfig(ctx.getToolConfig(), "image_api_key");
            if (apiKey != null && !apiKey.contains("{")) {
                headersBuilder.add("Authorization", "Bearer " + apiKey);
            }

            RequestBody body = RequestBody.create(
                    objectMapper.writeValueAsString(reqBody), JSON);

            Request request = new Request.Builder()
                    .url(endpoint)
                    .post(body)
                    .headers(headersBuilder.build())
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    return result(false, null, "图片生成失败: HTTP " + response.code());
                }

                String respBody = response.body() != null ? response.body().string() : "";
                String imageUrl = parseImageUrl(respBody);

                if (imageUrl == null) {
                    return result(false, null, "无法解析图片生成结果");
                }

                // 下载图片到本地 sandbox
                Path saveDir = Paths.get(ctx.getSandboxCwd());
                Files.createDirectories(saveDir);
                String fileName = "gen_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + ".png";
                Path savePath = saveDir.resolve(fileName);

                Request imgReq = new Request.Builder().url(imageUrl).build();
                try (Response imgResp = httpClient.newCall(imgReq).execute()) {
                    if (!imgResp.isSuccessful()) {
                        return result(true, "{\"url\": " + escapeJson(imageUrl) + "}", "图片已生成（下载到本地失败，但仍可发送图片链接）");
                    }
                    Files.write(savePath, Objects.requireNonNull(imgResp.body()).bytes());
                }

                // 返回相对路径给 LLM，LLM 知道这个路径后需要通过系统内置的图片发送功能发送
                return result(true,
                        "{\"local_path\": " + escapeJson(savePath.toString()) + ", \"original_url\": " + escapeJson(imageUrl) + ", \"file_name\": " + escapeJson(fileName) + "}",
                        "已生成 1 张图片，保存为 " + fileName + "（请通过系统发送图片功能发送给买家）");

            }

        } catch (Exception e) {
            log.warn("[ImageGenTool] 生成失败: {}", e.getMessage());
            return result(false, null, "图片生成失败: " + e.getMessage());
        }
    }

    private String parseImageUrl(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode data = root.get("data");
            if (data != null && data.isArray() && data.size() > 0) {
                JsonNode first = data.get(0);
                JsonNode url = first.get("url");
                if (url != null) return url.asText();
                JsonNode b64Json = first.get("b64_json");
                if (b64Json != null) return "data:image/png;base64," + b64Json.asText();
            }
        } catch (Exception e) {
            log.warn("[ImageGenTool] 解析图片URL失败: {}", e.getMessage());
        }
        return null;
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

    private String escapeJson(String s) {
        if (s == null) return "\"\"";
        return "\"" + s.replace("\\", "\\\\")
                        .replace("\"", "\\\"")
                        .replace("\n", "\\n")
                        .replace("\r", "\\r") + "\"";
    }

    private ClaudeToolCallResult result(boolean ok, String data, String summary) {
        return ClaudeToolCallResult.builder()
                .ok(ok).data(data).summary(summary)
                .error(ok ? null : summary).build();
    }
}
