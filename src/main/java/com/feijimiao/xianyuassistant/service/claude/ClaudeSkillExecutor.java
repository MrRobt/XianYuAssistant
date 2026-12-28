package com.feijimiao.xianyuassistant.service.claude;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feijimiao.xianyuassistant.config.claude.ClaudeSkillConfig;
import com.feijimiao.xianyuassistant.config.claude.DynamicClaudeChatClientManager;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSession;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSessionMessage;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSkill;
import com.feijimiao.xianyuassistant.entity.bo.ClaudeSkillConfigBO;
import com.feijimiao.xianyuassistant.entity.bo.ClaudeToolCallResult;
import com.feijimiao.xianyuassistant.entity.bo.ToolExecutionContext;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageData;
import com.feijimiao.xianyuassistant.service.AccountService;
import com.feijimiao.xianyuassistant.service.SentMessageSaveService;
import com.feijimiao.xianyuassistant.service.SysSettingService;
import com.feijimiao.xianyuassistant.service.WebSocketService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Claude 技能执行器
 * 串联会话、ChatModel、工具调用循环，生成最终回复并发送
 */
@Slf4j
@Component
public class ClaudeSkillExecutor {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private DynamicClaudeChatClientManager chatClientManager;

    @Autowired
    private ClaudeSessionService sessionService;

    @Autowired
    private ClaudeToolRegistry toolRegistry;

    @Autowired
    private ClaudeSkillConfig skillConfig;

    @Autowired
    private WebSocketService webSocketService;

    @Autowired
    private SentMessageSaveService sentMessageSaveService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private ClaudeCliService claudeCliService;

    @Autowired
    private SysSettingService sysSettingService;

    /** 会话级串行锁：同一 session_key 串行执行 */
    private final ConcurrentHashMap<String, ReentrantLock> sessionLocks = new ConcurrentHashMap<>();

    /**
     * 主入口
     *
     * @param msg 买家消息
     * @param cfg 已选中的技能配置（CLI 模式下可为 null，用默认系统提示词）
     * @return 最终回复内容（null = 未执行）
     */
    public String execute(ChatMessageData msg, ClaudeSkillConfigBO cfg) {
        Long accountId = msg.getXianyuAccountId();
        String xyGoodsId = msg.getXyGoodsId();
        String buyerUserId = msg.getSenderUserId();

        // CLI 模式下 cfg 可为 null：构造一个默认 cfg 给 CLI 用（system prompt 由 Claude 自带）
        if (cfg == null) {
            cfg = new ClaudeSkillConfigBO();
            XianyuClaudeSkill defaultSkill = new XianyuClaudeSkill();
            defaultSkill.setSkillCode("cli_default");
            defaultSkill.setSkillName("Claude CLI 默认（buyer binding 触发）");
            defaultSkill.setSkillType(3); // PLAIN_TEXT
            // 优先读 sys_setting.claude_default_system_prompt；为空则用内置默认
            String promptOverride = sysSettingService.getSettingValue("claude_default_system_prompt");
            defaultSkill.setSystemPrompt(
                    promptOverride != null && !promptOverride.isBlank()
                            ? promptOverride
                            : "你是一个专业的闲鱼卖家助手，负责回答买家关于已购商品的问题。请用简洁、口语化的中文回复。"
            );
            defaultSkill.setMaxToolCalls(0);
            defaultSkill.setMaxSessionMessages(40);
            defaultSkill.setDefaultModel("claude-sonnet-5");
            cfg.setSkill(defaultSkill);
            // 同步 effective 字段（CLI 模式无 binding 表，effective 直接等于 skill 默认值）
            cfg.setEffectiveMaxSessionMessages(defaultSkill.getMaxSessionMessages());
            cfg.setEffectiveMaxToolCalls(defaultSkill.getMaxToolCalls());
            cfg.setEffectiveModel(defaultSkill.getDefaultModel());
            cfg.setEffectiveSystemPrompt(defaultSkill.getSystemPrompt());
        }

        // session key：CLI 模式按 (account, goods, buyer) 不按 skill 切；Spring AI 模式按 skill 切
        Long skillIdForKey = cfg.getSkill() != null && cfg.getSkill().getId() != null
                ? cfg.getSkill().getId() : 0L;
        String sessionKey = buildSessionKey(accountId, xyGoodsId, buyerUserId, skillIdForKey);

        // 获取/创建会话
        XianyuClaudeSession session = sessionService.getOrCreate(
                sessionKey, accountId, xyGoodsId, buyerUserId,
                skillIdForKey, cfg.getSkill().getSkillCode());

        // 串行化同会话执行
        ReentrantLock lock = sessionLocks.computeIfAbsent(sessionKey, k -> new ReentrantLock());
        lock.lock();
        try {
            return doExecute(session, msg, cfg);
        } catch (Exception e) {
            log.error("[ClaudeExecutor] 执行异常: sessionKey={}, pnmId={}", sessionKey, msg.getPnmId(), e);
            return null;
        } finally {
            lock.unlock();
        }
    }

    private String doExecute(XianyuClaudeSession session, ChatMessageData msg, ClaudeSkillConfigBO cfg) {
        Long accountId = msg.getXianyuAccountId();
        String xyGoodsId = msg.getXyGoodsId();
        String sId = msg.getSId();
        String cid = sId == null ? "" : sId.replace("@goofish", "");
        String toId = cid;

        // Step 1 改造：根据 sys_setting 开关决定走 Claude CLI 还是 Spring AI
        // 默认走 Spring AI；claude_use_cli=1 时改走容器内 Claude Code CLI（业务层 XA，干活层 CLI）
        boolean useCli = "1".equals(sysSettingService.getSettingValue("claude_use_cli"));
        if (useCli) {
            return doExecuteViaCli(session, msg, cfg, accountId, xyGoodsId, cid, toId);
        }

        ChatModel chatModel = chatClientManager.getChatModel();
        if (chatModel == null) {
            log.warn("[ClaudeExecutor] ChatModel 不可用（API Key 未配置），跳过: sessionKey={}", session.getSessionKey());
            return null;
        }

        // 1. 加载历史 + 当前 user
        int historyLimit = cfg.getEffectiveMaxSessionMessages();
        List<XianyuClaudeSessionMessage> history = sessionService.loadHistory(session.getId(), historyLimit);
        List<Message> messages = new ArrayList<>();
        if (cfg.getEffectiveSystemPrompt() != null && !cfg.getEffectiveSystemPrompt().isBlank()) {
            messages.add(new SystemMessage(cfg.getEffectiveSystemPrompt()));
        }
        for (XianyuClaudeSessionMessage h : history) {
            Message m = toSpringMessage(h);
            if (m != null) messages.add(m);
        }
        String userText = msg.getMsgContent() == null ? "" : msg.getMsgContent();
        messages.add(new UserMessage(userText));
        sessionService.saveMessage(session.getId(), "user", userText, null, null);

        // 2. 构造 ChatOptions
        String model = cfg.getEffectiveModel() != null ? cfg.getEffectiveModel() : skillConfig.getDefaultModel();
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(model)
                .temperature(0.7)
                .maxTokens(4096)
                .build();

        // 3. 循环
        int maxToolCalls = cfg.getEffectiveMaxToolCalls();
        int toolCallCount = 0;
        String finalContent = null;

        for (int round = 0; round < maxToolCalls + 1; round++) {
            Prompt prompt = new Prompt(messages, options);
            ChatResponse response;
            try {
                response = chatModel.call(prompt);
            } catch (Exception e) {
                log.error("[ClaudeExecutor] ChatModel 调用失败: sessionKey={}", session.getSessionKey(), e);
                return null;
            }
            AssistantMessage assistantMsg = response.getResult().getOutput();
            if (assistantMsg == null) {
                log.warn("[ClaudeExecutor] AssistantMessage 为空，终止: sessionKey={}", session.getSessionKey());
                return null;
            }

            messages.add(assistantMsg);
            String assistantText = assistantMsg.getText() == null ? "" : assistantMsg.getText();
            sessionService.saveMessage(session.getId(), "assistant", assistantText, null, null);

            List<AssistantMessage.ToolCall> toolCalls = assistantMsg.getToolCalls();
            if (toolCalls == null || toolCalls.isEmpty()) {
                finalContent = assistantText;
                break;
            }

            if (toolCallCount >= maxToolCalls) {
                log.warn("[ClaudeExecutor] 工具调用次数达上限 ({}), 终止: sessionKey={}", maxToolCalls, session.getSessionKey());
                finalContent = assistantText + "\n\n（已达工具调用上限）";
                break;
            }

            // 4. 执行工具
            List<ToolResponseMessage.ToolResponse> toolResponses = new ArrayList<>();
            for (AssistantMessage.ToolCall tc : toolCalls) {
                toolCallCount++;
                Map<String, Object> args = parseArgs(tc.arguments());
                ToolExecutionContext toolCtx = new ToolExecutionContext();
                toolCtx.setSessionId(session.getId());
                toolCtx.setSessionKey(session.getSessionKey());
                toolCtx.setSandboxCwd(skillConfig.getSandboxCwd());
                toolCtx.setTimeoutMs(skillConfig.getSandboxTimeoutMs());
                toolCtx.setMaxOutputBytes(skillConfig.getSandboxMaxOutputBytes());
                toolCtx.setToolConfig(cfg.getEffectiveToolConfig());

                ClaudeToolCallResult result;
                try {
                    result = toolRegistry.executeTool(tc.name(), args, toolCtx);
                } catch (Exception e) {
                    log.error("[ClaudeExecutor] 工具执行异常: tool={}", tc.name(), e);
                    result = ClaudeToolCallResult.builder()
                            .ok(false)
                            .error("工具执行异常: " + e.getMessage())
                            .summary("工具执行异常")
                            .build();
                }
                String responseData = result.isOk()
                        ? (result.getData() != null ? result.getData() : (result.getSummary() != null ? result.getSummary() : "OK"))
                        : "Error: " + result.getError();
                toolResponses.add(new ToolResponseMessage.ToolResponse(tc.id(), tc.name(), responseData));
                sessionService.saveMessage(session.getId(), "tool", responseData, tc.id(), tc.name());
            }
            messages.add(ToolResponseMessage.builder().responses(toolResponses).build());
        }

        if (finalContent == null || finalContent.isBlank()) {
            log.warn("[ClaudeExecutor] 无可发送内容: sessionKey={}", session.getSessionKey());
            return null;
        }

        // 5. 发消息到闲鱼（Spring AI 分支）
        return sendToXianyu(accountId, cid, toId, xyGoodsId, session.getSessionKey(), finalContent);
    }

    /**
     * CLI 模式：从 session 表拿历史 → 调容器内 Claude Code CLI → 回填 assistant 消息 → 发闲鱼
     */
    private String doExecuteViaCli(XianyuClaudeSession session, ChatMessageData msg, ClaudeSkillConfigBO cfg,
                                   Long accountId, String xyGoodsId, String cid, String toId) {
        // 1. 加载历史
        int historyLimit = cfg.getEffectiveMaxSessionMessages();
        List<XianyuClaudeSessionMessage> history = sessionService.loadHistory(session.getId(), historyLimit);
        String userText = msg.getMsgContent() == null ? "" : msg.getMsgContent();

        // 2. 存档 user message
        sessionService.saveMessage(session.getId(), "user", userText, null, null);

        // 3. 调 Claude CLI
        String reply;
        try {
            reply = claudeCliService.execute(
                    accountId, xyGoodsId, msg.getSenderUserId(),
                    cfg.getEffectiveSystemPrompt(), history, userText);
        } catch (Exception e) {
            log.error("[ClaudeExecutor-CLI] 调用异常: sessionKey={}", session.getSessionKey(), e);
            return null;
        }

        if (reply == null || reply.isBlank()) {
            log.warn("[ClaudeExecutor-CLI] Claude CLI 未产出回复: sessionKey={}", session.getSessionKey());
            return null;
        }

        // 4. 存档 assistant message
        sessionService.saveMessage(session.getId(), "assistant", reply, null, null);

        // 5. 发闲鱼
        return sendToXianyu(accountId, cid, toId, xyGoodsId, session.getSessionKey(), reply);
    }

    private String sendToXianyu(Long accountId, String cid, String toId, String xyGoodsId,
                                String sessionKey, String finalContent) {
        try {
            boolean sent = webSocketService.sendMessage(accountId, cid, toId, finalContent);
            if (sent) {
                sentMessageSaveService.saveAiAssistantReply(accountId, cid, toId, finalContent, xyGoodsId);
                log.info("[ClaudeExecutor] 回复已发送: sessionKey={}, 长度={}", sessionKey, finalContent.length());
            } else {
                log.warn("[ClaudeExecutor] 发送失败（WebSocket 未连接）: sessionKey={}", sessionKey);
            }
        } catch (Exception e) {
            log.error("[ClaudeExecutor] 发送异常: sessionKey={}", sessionKey, e);
        }
        return finalContent;
    }

    private Message toSpringMessage(XianyuClaudeSessionMessage h) {
        if (h.getRole() == null) return null;
        String content = h.getContent() == null ? "" : h.getContent();
        switch (h.getRole()) {
            case "user":
                return new UserMessage(content);
            case "assistant":
                return new AssistantMessage(content);
            case "system":
                return new SystemMessage(content);
            case "tool":
                // 跳过；tool 消息应成对出现于 assistant 之后，下一轮 prompt 已带
                return null;
            default:
                return null;
        }
    }

    private Map<String, Object> parseArgs(String arguments) {
        if (arguments == null || arguments.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(arguments, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            log.warn("[ClaudeExecutor] 解析工具参数失败: {}", e.getMessage());
            Map<String, Object> fallback = new HashMap<>();
            fallback.put("raw", arguments);
            return fallback;
        }
    }

    private String buildSessionKey(Long accountId, String xyGoodsId, String buyerUserId, Long skillId) {
        String raw = accountId + ":" + xyGoodsId + ":" + buyerUserId + ":" + skillId;
        return raw.length() > 200 ? raw.substring(0, 200) : raw;
    }
}