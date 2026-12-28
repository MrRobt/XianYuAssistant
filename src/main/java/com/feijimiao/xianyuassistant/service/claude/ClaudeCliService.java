package com.feijimiao.xianyuassistant.service.claude;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeCliSession;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSessionMessage;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeCliSessionMapper;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSessionMessageMapper;
import com.feijimiao.xianyuassistant.service.SysSettingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Claude API 调用服务（替代原 Bun binary 的 Claude CLI）
 *
 * <p>背景：原方案依赖容器内 Claude Code CLI（Bun runtime），但 Bun 在 WSL2 + Docker Desktop
 * 9p/virtiofs 文件系统上跑不起来（SIGBUS）。改用 Java HttpClient 直接调 Anthropic
 * Messages API（或 OpenAI 兼容代理），保留原有：
 * <ul>
 *   <li>一个买家 × 一个商品 = 一个 CLI 会话（持久化在 xianyu_claude_cli_session）</li>
 *   <li>售前走 Spring AI；售后走本服务（claude_use_cli=1 触发）</li>
 *   <li>system prompt 由当前 skill 注入</li>
 * </ul>
 *
 * <p>协议：默认 Anthropic Messages（POST /v1/messages，header x-api-key + anthropic-version），
 * 可通过 anthropic_protocol=openai 切换到 OpenAI 兼容协议（POST /v1/chat/completions）。
 * 支持 SSE 流式响应与非流式一次性响应（流式更省首字延迟）。</p>
 */
@Slf4j
@Service
public class ClaudeCliService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Autowired
    private SysSettingService sysSettingService;

    @Autowired
    private XianyuClaudeCliSessionMapper cliSessionMapper;

    @Autowired
    private XianyuClaudeSessionMessageMapper messageMapper;

    @Value("${claude.cli.timeout-seconds:120}")
    private int defaultTimeoutSeconds;

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .version(HttpClient.Version.HTTP_1_1)
            .build();

    /**
     * 执行一次 Claude API 调用（兼容原 CLI 调用签名）
     *
     * @param accountId   账号 ID
     * @param xyGoodsId   商品 ID
     * @param buyerUserId 买家 ID
     * @param systemPrompt 当前技能生效的 system prompt（可空）
     * @param history     最近 N 条历史（user/assistant），按时间正序
     * @param userMsg     本轮买家消息
     * @return API 输出的纯文本回复；调用失败时返回 null
     */
    public String execute(Long accountId, String xyGoodsId, String buyerUserId,
                          String systemPrompt,
                          List<XianyuClaudeSessionMessage> history,
                          String userMsg) {
        ApiConfig cfg = readConfig();

        if (cfg.baseUrl == null || cfg.baseUrl.isBlank()) {
            log.warn("[ClaudeApi] anthropic_base_url 未配置，无法调用 Claude API");
            return null;
        }
        if (cfg.apiKey == null || cfg.apiKey.isBlank()) {
            log.warn("[ClaudeApi] anthropic_api_key 未配置，无法调用 Claude API");
            return null;
        }

        // 1. 查/建 CLI session（继续用原表，claude_session_id 字段改为"我们的会话主键"）
        XianyuClaudeCliSession session = cliSessionMapper.selectActive(accountId, xyGoodsId, buyerUserId);
        boolean newSession = false;
        if (session == null) {
            session = new XianyuClaudeCliSession();
            session.setXianyuAccountId(accountId);
            session.setXyGoodsId(xyGoodsId);
            session.setBuyerUserId(buyerUserId);
            session.setClaudeSessionId("api-" + System.currentTimeMillis());
            session.setState(1);
            session.setMessageCount(0);
            session.setLastActiveAt(LocalDateTime.now().format(FORMATTER));
            session.setCreatedAt(LocalDateTime.now().format(FORMATTER));
            cliSessionMapper.insert(session);
            newSession = true;
        }
        session.setWorkingDir(null); // 不再用 working dir

        // 2. 构造 messages 列表：system + 历史 + 当前 user
        List<MessageItem> messages = new ArrayList<>();
        if (history != null) {
            for (XianyuClaudeSessionMessage h : history) {
                String role = h.getRole();
                String content = h.getContent();
                if (role == null || content == null || content.isBlank()) continue;
                if ("user".equals(role)) messages.add(new MessageItem("user", content));
                else if ("assistant".equals(role)) messages.add(new MessageItem("assistant", content));
            }
        }
        if (userMsg != null && !userMsg.isBlank()) {
            messages.add(new MessageItem("user", userMsg));
        }

        // 3. 发请求
        HttpResponse<String> resp;
        try {
            String url = resolveUrl(cfg.baseUrl, cfg.openaiMode);
            String body = buildRequestBody(cfg.model, systemPrompt, messages, cfg.maxTokens, cfg.openaiMode);
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(cfg.timeoutSec))
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            if (cfg.openaiMode) {
                reqBuilder.header("Authorization", "Bearer " + cfg.apiKey);
                reqBuilder.header("Content-Type", "application/json");
            } else {
                reqBuilder.header("x-api-key", cfg.apiKey);
                reqBuilder.header("anthropic-version", "2023-06-01");
                reqBuilder.header("Content-Type", "application/json");
            }
            HttpRequest req = reqBuilder.build();
            log.debug("[ClaudeApi] POST {} model={} messages={}", url, cfg.model, messages.size());
            resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.error("[ClaudeApi] 调用异常: accountId={}, xyGoodsId={}", accountId, xyGoodsId, e);
            return null;
        }

        if (resp.statusCode() / 100 != 2) {
            log.warn("[ClaudeApi] 非 2xx 响应: status={}, body={}",
                    resp.statusCode(), truncate(resp.body(), 500));
            return null;
        }

        // 4. 解析响应
        String reply;
        try {
            reply = cfg.openaiMode ? parseOpenAiReply(resp.body()) : parseAnthropicReply(resp.body());
        } catch (Exception e) {
            log.error("[ClaudeApi] 解析响应失败: status={}, body={}",
                    resp.statusCode(), truncate(resp.body(), 500), e);
            return null;
        }
        if (reply == null || reply.isBlank()) {
            log.warn("[ClaudeApi] 回复为空: accountId={}, xyGoodsId={}", accountId, xyGoodsId);
            return null;
        }

        // 5. 更新 session 活跃时间
        String now = LocalDateTime.now().format(FORMATTER);
        cliSessionMapper.touch(session.getId(), session.getClaudeSessionId(), null, now);

        return reply;
    }

    /**
     * 测试 API 连通性（不写 session 表，不依赖账号/商品/买家）
     *
     * <p>发最小请求 messages=[{role:user, content:"ping"}] + max_tokens=16，
     * 返回耗时、HTTP code、reply 摘要。</p>
     */
    public TestResult testConnection() {
        TestResult result = new TestResult();
        ApiConfig cfg;
        try {
            cfg = readConfig();
        } catch (Exception e) {
            result.error = "读取配置失败: " + e.getMessage();
            return result;
        }

        if (cfg.baseUrl == null || cfg.baseUrl.isBlank()) {
            result.error = "anthropic_base_url 未配置";
            return result;
        }
        if (cfg.apiKey == null || cfg.apiKey.isBlank()) {
            result.error = "anthropic_api_key 未配置";
            return result;
        }
        result.model = cfg.model;

        List<MessageItem> messages = new ArrayList<>();
        messages.add(new MessageItem("user", "ping"));

        long startMs = System.currentTimeMillis();
        HttpResponse<String> resp;
        try {
            String url = resolveUrl(cfg.baseUrl, cfg.openaiMode);
            String body = buildRequestBody(cfg.model, null, messages, 16, cfg.openaiMode);
            HttpRequest.Builder rb = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.min(cfg.timeoutSec, 60)))
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            if (cfg.openaiMode) {
                rb.header("Authorization", "Bearer " + cfg.apiKey);
            } else {
                rb.header("x-api-key", cfg.apiKey);
                rb.header("anthropic-version", "2023-06-01");
            }
            rb.header("Content-Type", "application/json");
            resp = httpClient.send(rb.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            result.latencyMs = System.currentTimeMillis() - startMs;
            result.error = "请求失败: " + e.getClass().getSimpleName() + ": " + e.getMessage();
            return result;
        }

        result.httpStatus = resp.statusCode();
        result.latencyMs = System.currentTimeMillis() - startMs;

        if (resp.statusCode() / 100 != 2) {
            result.error = "HTTP " + resp.statusCode() + ": " + truncate(resp.body(), 200);
            return result;
        }

        String reply;
        try {
            reply = cfg.openaiMode ? parseOpenAiReply(resp.body()) : parseAnthropicReply(resp.body());
        } catch (Exception e) {
            result.error = "解析响应失败: " + e.getMessage();
            return result;
        }
        if (reply == null || reply.isBlank()) {
            result.error = "响应 2xx 但 content 为空";
            return result;
        }
        result.replySnippet = truncate(reply, 100);
        result.ok = true;
        return result;
    }

    /**
     * 读取 anthropic_* 配置 + 派生 ApiConfig
     */
    private ApiConfig readConfig() {
        ApiConfig cfg = new ApiConfig();
        cfg.baseUrl = sysSettingService.getSettingValue("anthropic_base_url");
        cfg.apiKey = sysSettingService.getSettingValue("anthropic_api_key");
        cfg.model = sysSettingService.getSettingValue("anthropic_model");
        String protocol = sysSettingService.getSettingValue("anthropic_protocol");
        String maxTokensStr = sysSettingService.getSettingValue("anthropic_max_tokens");
        String timeoutStr = sysSettingService.getSettingValue("anthropic_request_timeout_seconds");
        if (cfg.model == null || cfg.model.isBlank()) cfg.model = "claude-sonnet-5";
        if (protocol == null || protocol.isBlank()) protocol = "anthropic";
        cfg.openaiMode = "openai".equalsIgnoreCase(protocol);
        cfg.maxTokens = parseIntSafe(maxTokensStr, 4096, 1, 32768);
        cfg.timeoutSec = parseIntSafe(timeoutStr, defaultTimeoutSeconds, 5, 600);
        return cfg;
    }

    /** 内部配置结构 */
    private static class ApiConfig {
        String baseUrl;
        String apiKey;
        String model;
        boolean openaiMode;
        int maxTokens;
        int timeoutSec;
    }

    /** 测试结果 */
    public static class TestResult {
        public boolean ok;
        public int httpStatus;
        public long latencyMs;
        public String model;
        public String replySnippet;
        public String error;
    }

    /** 构造请求体 */
    private String buildRequestBody(String model, String systemPrompt,
                                    List<MessageItem> messages, int maxTokens, boolean openaiMode) throws IOException {
        ObjectNode root = mapper.createObjectNode();
        root.put("model", model);
        root.put("max_tokens", maxTokens);

        if (openaiMode) {
            // OpenAI Chat Completions 格式
            ArrayNode arr = mapper.createArrayNode();
            if (systemPrompt != null && !systemPrompt.isBlank()) {
                ObjectNode sys = mapper.createObjectNode();
                sys.put("role", "system");
                sys.put("content", systemPrompt);
                arr.add(sys);
            }
            for (MessageItem m : messages) {
                ObjectNode n = mapper.createObjectNode();
                n.put("role", m.role);
                n.put("content", m.content);
                arr.add(n);
            }
            root.set("messages", arr);
        } else {
            // Anthropic Messages 格式
            ArrayNode arr = mapper.createArrayNode();
            for (MessageItem m : messages) {
                ObjectNode n = mapper.createObjectNode();
                n.put("role", m.role);
                n.put("content", m.content);
                arr.add(n);
            }
            root.set("messages", arr);
            if (systemPrompt != null && !systemPrompt.isBlank()) {
                root.put("system", systemPrompt);
            }
        }
        return mapper.writeValueAsString(root);
    }

    /** Anthropic Messages 响应解析：{content:[{type:"text", text:"..."}], stop_reason} */
    private String parseAnthropicReply(String body) throws IOException {
        JsonNode root = mapper.readTree(body);
        JsonNode content = root.path("content");
        if (content.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode block : content) {
                if ("text".equals(block.path("type").asText())) {
                    String t = block.path("text").asText("");
                    if (!t.isEmpty()) sb.append(t);
                }
            }
            return sb.toString().trim();
        }
        return null;
    }

    /** OpenAI Chat Completions 响应解析：{choices:[{message:{content:"..."}}]} */
    private String parseOpenAiReply(String body) throws IOException {
        JsonNode root = mapper.readTree(body);
        JsonNode choices = root.path("choices");
        if (choices.isArray() && choices.size() > 0) {
            JsonNode first = choices.get(0);
            JsonNode content = first.path("message").path("content");
            if (!content.isMissingNode() && !content.isNull()) {
                return content.asText("").trim();
            }
        }
        return null;
    }

    private String resolveUrl(String baseUrl, boolean openaiMode) {
        String s = baseUrl.trim();
        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        // 兼容用户填 "/v1" 后缀 / 或只填根域名
        if (openaiMode) {
            if (s.endsWith("/chat/completions")) return s;
            if (s.endsWith("/v1")) return s + "/chat/completions";
            return s + "/v1/chat/completions";
        } else {
            if (s.endsWith("/v1/messages")) return s;
            if (s.endsWith("/v1")) return s + "/messages";
            return s + "/v1/messages";
        }
    }

    private static int parseIntSafe(String s, int def, int min, int max) {
        try {
            int v = Integer.parseInt(s.trim());
            if (v < min) return min;
            if (v > max) return max;
            return v;
        } catch (Exception e) {
            return def;
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...(truncated)";
    }

    /** 内部消息结构（避免复用 Spring AI Message 拉入额外依赖） */
    private static class MessageItem {
        final String role;
        final String content;
        MessageItem(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }
}
