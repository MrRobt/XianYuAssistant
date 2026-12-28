package com.feijimiao.xianyuassistant.scheduled;

import com.feijimiao.xianyuassistant.config.claude.ClaudeSkillConfig;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSessionMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Claude 会话 TTL 清理任务
 * 每 10 分钟清理 last_active_at 早于 (now - ttlMinutes) 的会话
 */
@Slf4j
@Component
public class ClaudeSessionCleanupTask {

    @Autowired
    private XianyuClaudeSessionMapper sessionMapper;

    @Autowired
    private ClaudeSkillConfig skillConfig;

    /** 每 10 分钟清理一次 */
    @Scheduled(fixedDelay = 10 * 60 * 1000L, initialDelay = 5 * 60 * 1000L)
    public void cleanup() {
        try {
            int ttl = skillConfig.getSessionTtlMinutes();
            int deleted = sessionMapper.deleteExpired(ttl);
            if (deleted > 0) {
                log.info("[ClaudeSessionCleanup] 清理过期会话: ttl={}min, deleted={}", ttl, deleted);
            }
        } catch (Exception e) {
            log.error("[ClaudeSessionCleanup] 清理异常", e);
        }
    }
}