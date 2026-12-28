package com.feijimiao.xianyuassistant.controller;

import com.feijimiao.xianyuassistant.common.ResultObject;
import com.feijimiao.xianyuassistant.config.claude.ClaudeSkillConfig;
import com.feijimiao.xianyuassistant.config.claude.DynamicClaudeChatClientManager;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSkill;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSkillMapper;
import com.feijimiao.xianyuassistant.service.claude.ClaudeToolRegistry;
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
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.*;

/**
 * Claude 技能调试 Controller
 * 提供 SSE 流式测试入口，方便前端调试技能效果（不走会话存储）
 */
@Slf4j
@RestController
@RequestMapping("/api/claude-skill-test")
public class ClaudeSkillTestController {

    @Autowired
    private DynamicClaudeChatClientManager chatClientManager;

    @Autowired
    private ClaudeToolRegistry toolRegistry;

    @Autowired
    private ClaudeSkillConfig skillConfig;

    @Autowired
    private XianyuClaudeSkillMapper skillMapper;

    /**
     * 测试入口：传入 skillId + msg，SSE 流式输出
     * 不写会话库，不发消息到闲鱼
     */
    @PostMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> stream(@RequestBody Map<String, Object> req) {
        Long skillId = req.get("skillId") == null ? null : ((Number) req.get("skillId")).longValue();
        String msg = (String) req.get("msg");
        if (skillId == null || msg == null || msg.isBlank()) {
            return Flux.just("[error] skillId 和 msg 必填");
        }

        XianyuClaudeSkill skill = skillMapper.selectById(skillId);
        if (skill == null) {
            return Flux.just("[error] 技能不存在: id=" + skillId);
        }

        ChatModel chatModel = chatClientManager.getChatModel();
        if (chatModel == null) {
            return Flux.just("[error] Claude 渠道不可用，请检查 claude_api_key / claude_base_url 配置");
        }

        String model = skill.getDefaultModel() != null && !skill.getDefaultModel().isBlank()
                ? skill.getDefaultModel() : skillConfig.getDefaultModel();
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(model)
                .temperature(0.7)
                .maxTokens(4096)
                .build();

        List<Message> messages = new ArrayList<>();
        if (skill.getSystemPrompt() != null && !skill.getSystemPrompt().isBlank()) {
            messages.add(new SystemMessage(skill.getSystemPrompt()));
        }
        messages.add(new UserMessage(msg));

        int maxToolCalls = skill.getMaxToolCalls() == null ? 5 : skill.getMaxToolCalls();
        final int[] toolCallCount = {0};
        final int finalMaxToolCalls = maxToolCalls;

        return Flux.create(sink -> {
            try {
                for (int round = 0; round < finalMaxToolCalls + 1; round++) {
                    Prompt prompt = new Prompt(messages, options);
                    ChatResponse response = chatModel.call(prompt);
                    AssistantMessage assistantMsg = response.getResult().getOutput();
                    if (assistantMsg == null) {
                        sink.next("[error] AssistantMessage 为空");
                        break;
                    }
                    messages.add(assistantMsg);
                    String text = assistantMsg.getText();
                    if (text != null && !text.isEmpty()) {
                        sink.next(text);
                    }

                    List<AssistantMessage.ToolCall> toolCalls = assistantMsg.getToolCalls();
                    if (toolCalls == null || toolCalls.isEmpty()) {
                        break;
                    }
                    if (toolCallCount[0] >= finalMaxToolCalls) {
                        sink.next("\n[已超过工具调用上限]");
                        break;
                    }

                    List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>();
                    for (AssistantMessage.ToolCall tc : toolCalls) {
                        toolCallCount[0]++;
                        Map<String, Object> args = new HashMap<>();
                        try {
                            if (tc.arguments() != null && !tc.arguments().isBlank()) {
                                args = new com.fasterxml.jackson.databind.ObjectMapper()
                                        .readValue(tc.arguments(), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
                            }
                        } catch (Exception ignored) {}
                        com.feijimiao.xianyuassistant.entity.bo.ToolExecutionContext toolCtx =
                                new com.feijimiao.xianyuassistant.entity.bo.ToolExecutionContext();
                        toolCtx.setSessionId(0L);
                        toolCtx.setSessionKey("test");
                        toolCtx.setSandboxCwd(skillConfig.getSandboxCwd());
                        toolCtx.setTimeoutMs(skillConfig.getSandboxTimeoutMs());
                        toolCtx.setMaxOutputBytes(skillConfig.getSandboxMaxOutputBytes());
                        toolCtx.setToolConfig(skill.getToolConfig());

                        com.feijimiao.xianyuassistant.entity.bo.ClaudeToolCallResult result =
                                toolRegistry.executeTool(tc.name(), args, toolCtx);
                        String data = result.isOk()
                                ? (result.getData() != null ? result.getData()
                                : (result.getSummary() != null ? result.getSummary() : "OK"))
                                : "Error: " + result.getError();
                        sink.next("\n[tool: " + tc.name() + "] " + (result.getSummary() != null ? result.getSummary() : ""));
                        responses.add(new ToolResponseMessage.ToolResponse(tc.id(), tc.name(), data));
                    }
                    messages.add(ToolResponseMessage.builder().responses(responses).build());
                }
            } catch (Exception e) {
                log.error("[ClaudeSkillTest] 调用异常", e);
                sink.next("[error] " + e.getMessage());
            } finally {
                sink.complete();
            }
        });
    }

    /** 工具清单（用于前端调试面板） */
    @PostMapping("/tools")
    public ResultObject<Set<String>> tools() {
        return ResultObject.success(toolRegistry.getRegisteredToolNames());
    }
}