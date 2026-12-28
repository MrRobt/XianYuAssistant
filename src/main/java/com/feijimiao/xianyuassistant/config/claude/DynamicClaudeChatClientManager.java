package com.feijimiao.xianyuassistant.config.claude;

import com.feijimiao.xianyuassistant.service.SysSettingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.SimpleApiKey;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * 动态 Claude ChatClient 管理器
 * 从数据库读取 API Key，动态创建/重建 ChatClient，无需重启服务
 * 线程安全：使用 ReadWriteLock 保护 ChatClient 的读写
 */
@Slf4j
@Component
public class DynamicClaudeChatClientManager {

    private static final String CLAUDE_API_KEY_SETTING = "anthropic_api_key";
    private static final String CLAUDE_BASE_URL_SETTING = "anthropic_base_url";
    private static final String CLAUDE_MODEL_SETTING = "anthropic_model";

    private static final String DEFAULT_MODEL = "claude-3-5-sonnet";

    @Autowired
    @Lazy
    private SysSettingService sysSettingService;

    @Value("${ai.enabled:false}")
    private boolean aiEnabled;

    @Value("${claude.cli.bin:/usr/local/bin/claude}")
    private String cliBin;

    /** 当前缓存的 API Key，用于判断是否需要重建 */
    private volatile String cachedApiKey;

    /** 当前缓存的 Base URL */
    private volatile String cachedBaseUrl;

    /** 当前缓存的 Model */
    private volatile String cachedModel;

    /** 当前 ChatClient 实例 */
    private volatile ChatClient chatClient;

    /** 当前 ChatModel 实例（用于 ClaudeSkillExecutor 手动控制 tool call 循环） */
    private volatile ChatModel chatModel;

    /** 读写锁，保护 ChatClient 的线程安全 */
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    /**
     * 获取 ChatClient 实例
     * 如果 API Key 未配置或为空，返回 null
     * 如果 API Key 发生变化，自动重建 ChatClient
     *
     * @return ChatClient 实例，未配置 API Key 时返回 null
     */
    public ChatClient getChatClient() {
        if (!aiEnabled) {
            log.debug("[DynamicClaude] AI功能未启用(ai.enabled=false)");
            return null;
        }

        // 从数据库读取当前配置
        String currentApiKey = getSettingValue(CLAUDE_API_KEY_SETTING);
        String currentBaseUrl = getSettingValue(CLAUDE_BASE_URL_SETTING);
        String currentModel = getSettingValue(CLAUDE_MODEL_SETTING);

        if (currentApiKey == null || currentApiKey.trim().isEmpty()) {
            log.debug("[DynamicClaude] API Key 未配置，Claude 功能不可用");
            return null;
        }

        // Base URL 为空时返回 null
        if (currentBaseUrl == null || currentBaseUrl.trim().isEmpty()) {
            log.debug("[DynamicClaude] Base URL 未配置，Claude 功能不可用");
            return null;
        }

        // 检查配置是否变化，需要重建
        boolean needRebuild = chatClient == null
                || !currentApiKey.equals(cachedApiKey)
                || !safeEquals(currentBaseUrl, cachedBaseUrl)
                || !safeEquals(currentModel, cachedModel);

        if (needRebuild) {
            lock.writeLock().lock();
            try {
                // 双重检查，防止并发重建
                boolean stillNeedRebuild = chatClient == null
                        || !currentApiKey.equals(cachedApiKey)
                        || !safeEquals(currentBaseUrl, cachedBaseUrl)
                        || !safeEquals(currentModel, cachedModel);

                if (stillNeedRebuild) {
                    log.info("[DynamicClaude] 检测到 Claude 配置变化，重建 ChatClient: baseUrl={}, model={}, apiKey={}***{}",
                            currentBaseUrl, currentModel,
                            currentApiKey.substring(0, Math.min(4, currentApiKey.length())),
                            currentApiKey.length() > 8 ? currentApiKey.substring(currentApiKey.length() - 4) : "****");

                    chatModel = buildChatModel(currentApiKey, currentBaseUrl, currentModel);
                    chatClient = ChatClient.builder(chatModel)
                            .defaultSystem((String) null)
                            .build();
                    cachedApiKey = currentApiKey;
                    cachedBaseUrl = currentBaseUrl;
                    cachedModel = currentModel;

                    log.info("[DynamicClaude] ChatClient 重建完成");
                }
            } catch (Exception e) {
                log.error("[DynamicClaude] ChatClient 重建失败", e);
                chatClient = null;
                chatModel = null;
                cachedApiKey = null;
                cachedBaseUrl = null;
                cachedModel = null;
            } finally {
                lock.writeLock().unlock();
            }
        }

        lock.readLock().lock();
        try {
            return chatClient;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 获取 ChatModel 实例（用于 ClaudeSkillExecutor 手动处理 tool call 循环）
     * 复用 ChatClient 缓存逻辑，确保 ChatModel 与 ChatClient 共享同一实例
     */
    public ChatModel getChatModel() {
        if (getChatClient() == null) {
            return null;
        }
        lock.readLock().lock();
        try {
            return chatModel;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * 检查 Claude 是否可用（API Key 已配置且 ai.enabled=true）
     */
    public boolean isAvailable() {
        if (!aiEnabled) {
            return false;
        }
        String apiKey = getSettingValue(CLAUDE_API_KEY_SETTING);
        String baseUrl = getSettingValue(CLAUDE_BASE_URL_SETTING);
        return apiKey != null && !apiKey.trim().isEmpty()
                && baseUrl != null && !baseUrl.trim().isEmpty();
    }

    /**
     * CLI 模式可用性：
     * 1) 容器内 claude 二进制存在 + 可执行
     * 2) 容器 env ANTHROPIC_BASE_URL 已设 OR sys_setting 里 claude_base_url 已设（任一即可，sys_setting 用于容器重启前"软启用"）
     */
    public boolean isCliAvailable() {
        if (!aiEnabled) return false;
        java.io.File bin = new java.io.File(cliBin);
        if (bin.exists() && bin.canExecute()) {
            // CLI binary present: also require env var to confirm Claude Code CLI mode
            String envUrl = System.getenv("ANTHROPIC_BASE_URL");
            if (envUrl != null && !envUrl.isBlank()) return true;
        }
        // 软启用：sys_setting 里有 anthropic_base_url + anthropic_api_key 即认为可用
        // 由 ClaudeCliService（Java HttpClient）真正调 API，无需 CLI binary
        String settingUrl = getSettingValue(CLAUDE_BASE_URL_SETTING);
        String settingKey = getSettingValue(CLAUDE_API_KEY_SETTING);
        return settingUrl != null && !settingUrl.trim().isEmpty()
                && settingKey != null && !settingKey.trim().isEmpty();
    }

    /**
     * 获取 Claude 状态信息
     */
    public ClaudeStatusInfo getStatusInfo() {
        ClaudeStatusInfo info = new ClaudeStatusInfo();
        info.setEnabled(aiEnabled);

        // CLI 模式状态
        String cliBaseUrl = System.getenv("ANTHROPIC_BASE_URL");
        boolean cliBinOk = new java.io.File(cliBin).exists() && new java.io.File(cliBin).canExecute();
        info.setCliBin(cliBin);
        info.setCliBinAvailable(cliBinOk);
        info.setCliBaseUrl(cliBaseUrl);
        // 软启用：CLI binary 不存在但 sys_setting 配了 base_url + api_key 也算可用（走 Java HttpClient）
        String softBaseUrl = getSettingValue(CLAUDE_BASE_URL_SETTING);
        String softApiKey = getSettingValue(CLAUDE_API_KEY_SETTING);
        boolean softOk = softBaseUrl != null && !softBaseUrl.isBlank()
                && softApiKey != null && !softApiKey.isBlank();
        info.setCliAvailable(cliBinOk && cliBaseUrl != null && !cliBaseUrl.isBlank() || softOk);

        if (!aiEnabled) {
            info.setAvailable(false);
            info.setMessage("AI功能未启用(ai.enabled=false)");
            return info;
        }

        String apiKey = getSettingValue(CLAUDE_API_KEY_SETTING);
        String baseUrl = getSettingValue(CLAUDE_BASE_URL_SETTING);
        String model = getSettingValue(CLAUDE_MODEL_SETTING);

        info.setBaseUrl(baseUrl);
        info.setModel(model != null ? model : DEFAULT_MODEL);

        boolean apiKeyConfigured = apiKey != null && !apiKey.trim().isEmpty();
        boolean baseUrlConfigured = baseUrl != null && !baseUrl.trim().isEmpty();

        info.setApiKeyConfigured(apiKeyConfigured);
        info.setBaseUrlConfigured(baseUrlConfigured);

        if (!apiKeyConfigured) {
            info.setAvailable(false);
            info.setMessage("Claude API Key 未配置，请在系统设置中配置 claude_api_key");
        } else if (!baseUrlConfigured) {
            info.setAvailable(false);
            info.setMessage("Claude Base URL 未配置，请在系统设置中配置 claude_base_url");
        } else {
            info.setAvailable(true);
            info.setMessage("Claude 服务可用");
        }

        return info;
    }

    /**
     * 强制重建 ChatClient（配置变更时调用）
     */
    public void forceRebuild() {
        log.info("[DynamicClaude] 收到强制重建信号，清除缓存");
        lock.writeLock().lock();
        try {
            cachedApiKey = null;
            cachedBaseUrl = null;
            cachedModel = null;
            chatClient = null;
            chatModel = null;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 构建 ChatModel 实例（与 ChatClient 共享同一个 model）
     */
    private ChatModel buildChatModel(String apiKey, String baseUrl, String model) {
        String effectiveBaseUrl = baseUrl.trim();
        String effectiveModel = (model != null && !model.trim().isEmpty()) ? model.trim() : DEFAULT_MODEL;

        // 创建 OpenAiApi 实例
        OpenAiApi openAiApi = OpenAiApi.builder()
                .apiKey(new SimpleApiKey(apiKey.trim()))
                .baseUrl(effectiveBaseUrl)
                .build();

        // 创建 ChatModel
        OpenAiChatOptions chatOptions = OpenAiChatOptions.builder()
                .model(effectiveModel)
                .temperature(0.7)
                .maxTokens(4096)
                .build();

        return OpenAiChatModel.builder()
                .openAiApi(openAiApi)
                .defaultOptions(chatOptions)
                .build();
    }

    private String getSettingValue(String key) {
        try {
            return sysSettingService.getSettingValue(key);
        } catch (Exception e) {
            log.warn("[DynamicClaude] 读取配置失败: key={}", key, e);
            return null;
        }
    }

    private static boolean safeEquals(String a, String b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return a.equals(b);
    }

    /**
     * Claude 状态信息
     */
    public static class ClaudeStatusInfo {
        private boolean enabled;
        private boolean available;
        private boolean apiKeyConfigured;
        private boolean baseUrlConfigured;
        private String message;
        private String baseUrl;
        private String model;
        private boolean cliAvailable;
        private boolean cliBinAvailable;
        private String cliBin;
        private String cliBaseUrl;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public boolean isAvailable() { return available; }
        public void setAvailable(boolean available) { this.available = available; }
        public boolean isApiKeyConfigured() { return apiKeyConfigured; }
        public void setApiKeyConfigured(boolean apiKeyConfigured) { this.apiKeyConfigured = apiKeyConfigured; }
        public boolean isBaseUrlConfigured() { return baseUrlConfigured; }
        public void setBaseUrlConfigured(boolean baseUrlConfigured) { this.baseUrlConfigured = baseUrlConfigured; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public boolean isCliAvailable() { return cliAvailable; }
        public void setCliAvailable(boolean cliAvailable) { this.cliAvailable = cliAvailable; }
        public boolean isCliBinAvailable() { return cliBinAvailable; }
        public void setCliBinAvailable(boolean cliBinAvailable) { this.cliBinAvailable = cliBinAvailable; }
        public String getCliBin() { return cliBin; }
        public void setCliBin(String cliBin) { this.cliBin = cliBin; }
        public String getCliBaseUrl() { return cliBaseUrl; }
        public void setCliBaseUrl(String cliBaseUrl) { this.cliBaseUrl = cliBaseUrl; }
    }
}
