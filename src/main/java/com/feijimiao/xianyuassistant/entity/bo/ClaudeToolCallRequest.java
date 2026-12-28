package com.feijimiao.xianyuassistant.entity.bo;

import lombok.Data;

@Data
public class ClaudeToolCallRequest {
    private String toolName;
    private String toolCallId;
    private Object arguments; // JSON object as parsed Map
}
