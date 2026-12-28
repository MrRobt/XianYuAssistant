package com.feijimiao.xianyuassistant.service.claude;

import com.feijimiao.xianyuassistant.entity.bo.ClaudeToolCallResult;
import com.feijimiao.xianyuassistant.entity.bo.ToolExecutionContext;
import com.feijimiao.xianyuassistant.service.claude.tool.FileReadTool;
import com.feijimiao.xianyuassistant.service.claude.tool.ImageGenTool;
import com.feijimiao.xianyuassistant.service.claude.tool.PythonExecTool;
import com.feijimiao.xianyuassistant.service.claude.tool.WebSearchTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.*;

@Slf4j
@Component
public class ClaudeToolRegistry {

    private final Map<String, ToolExecutor> registry = new HashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public ClaudeToolRegistry(
            Optional<FileReadTool> fileReadTool,
            Optional<PythonExecTool> pythonExecTool,
            Optional<WebSearchTool> webSearchTool,
            Optional<ImageGenTool> imageGenTool) {
        fileReadTool.ifPresent(t -> registry.put(t.name(), t));
        pythonExecTool.ifPresent(t -> registry.put(t.name(), t));
        webSearchTool.ifPresent(t -> registry.put(t.name(), t));
        imageGenTool.ifPresent(t -> registry.put(t.name(), t));
        log.info("[ClaudeToolRegistry] 已注册工具: {}", registry.keySet());
    }

    /**
     * 根据 skill_code 筛选该技能可用的工具
     */
    public List<ToolExecutor> getToolsForSkill(String skillCode, String toolDefinitionsJson) {
        if (toolDefinitionsJson == null || toolDefinitionsJson.isBlank()) {
            return Collections.emptyList();
        }
        try {
            var node = objectMapper.readTree(toolDefinitionsJson);
            if (!node.isArray()) return Collections.emptyList();

            List<ToolExecutor> tools = new ArrayList<>();
            for (var item : node) {
                String name = item.at("/function/name").asText(null);
                if (name != null && registry.containsKey(name)) {
                    tools.add(registry.get(name));
                }
            }
            return tools;
        } catch (Exception e) {
            log.warn("[ClaudeToolRegistry] 解析 tool_definitions 失败: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 执行指定工具
     */
    public ClaudeToolCallResult executeTool(String toolName, Map<String, Object> args, ToolExecutionContext ctx) {
        ToolExecutor executor = registry.get(toolName);
        if (executor == null) {
            return ClaudeToolCallResult.builder()
                    .ok(false).error("未找到工具: " + toolName)
                    .build();
        }
        log.info("[ClaudeToolRegistry] 执行工具: {}", toolName);
        return executor.execute(args, ctx);
    }

    public boolean hasTool(String toolName) {
        return registry.containsKey(toolName);
    }

    public Set<String> getRegisteredToolNames() {
        return Collections.unmodifiableSet(registry.keySet());
    }
}
