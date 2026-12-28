package com.feijimiao.xianyuassistant.service.claude;

import com.feijimiao.xianyuassistant.entity.bo.ClaudeToolCallResult;
import com.feijimiao.xianyuassistant.entity.bo.ToolExecutionContext;

import java.util.Map;

public interface ToolExecutor {
    /**
     * 工具名称（对应 tool_definitions JSON 中的 function.name）
     */
    String name();

    /**
     * 执行工具
     * @param args 从 LLM 传来的参数（JSON object as Map）
     * @param ctx 执行上下文
     * @return 执行结果
     */
    ClaudeToolCallResult execute(Map<String, Object> args, ToolExecutionContext ctx);
}
