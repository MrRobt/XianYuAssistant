package com.feijimiao.xianyuassistant.entity.bo;

import lombok.Data;

@Data
public class ToolExecutionContext {
    private Long sessionId;
    private String sessionKey;
    private String sandboxCwd;
    private int timeoutMs;
    private int maxOutputBytes;
    private String toolConfig; // JSON from skill
}
