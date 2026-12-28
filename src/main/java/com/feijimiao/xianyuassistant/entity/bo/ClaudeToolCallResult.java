package com.feijimiao.xianyuassistant.entity.bo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ClaudeToolCallResult {
    private boolean ok;
    private String data;       // JSON string or plain text
    private String summary;    // 人类可读一句话
    private String error;
}
