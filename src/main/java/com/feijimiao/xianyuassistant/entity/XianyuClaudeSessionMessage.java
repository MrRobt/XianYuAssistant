package com.feijimiao.xianyuassistant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("xianyu_claude_session_message")
public class XianyuClaudeSessionMessage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sessionId;
    private String role;        // user / assistant / tool / system
    private String content;
    private String toolCallId;
    private String toolName;
    private Integer tokenEstimate;
    private String createdAt;
}
