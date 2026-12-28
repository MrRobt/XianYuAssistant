package com.feijimiao.xianyuassistant.entity.bo;

import lombok.Data;

@Data
public class ClaudeSessionContextBO {
    private Long sessionId;
    private String sessionKey;
    private ClaudeSkillConfigBO skillConfig;
    private int toolCallCount;      // 本次调用的累计 tool_calls 次数
    private int totalToolCalls;     // 本次回复的上限
}
