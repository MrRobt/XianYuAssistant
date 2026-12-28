package com.feijimiao.xianyuassistant.config.claude;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "claude.skill")
public class ClaudeSkillConfig {
    private boolean enabled = true;
    private int sessionTtlMinutes = 30;
    private int sandboxTimeoutMs = 10000;
    private int sandboxMaxOutputBytes = 4096;
    private String sandboxCwd = System.getProperty("user.home") + "/.xianyu/claude_sandbox";
    private String defaultModel = "claude-3-5-sonnet";
}
