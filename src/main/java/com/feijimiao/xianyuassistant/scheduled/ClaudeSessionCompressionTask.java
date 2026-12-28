package com.feijimiao.xianyuassistant.scheduled;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.feijimiao.xianyuassistant.config.claude.ClaudeSkillConfig;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSession;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSessionMessage;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSessionMapper;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSessionMessageMapper;
import com.feijimiao.xianyuassistant.service.claude.ClaudeSessionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Claude 会话自动压缩任务
 * 每 5 分钟扫描 message_count > skill.max_session_messages 的会话，触发压缩（保留最近 N/2 条）
 */
@Slf4j
@Component
public class ClaudeSessionCompressionTask {

    @Autowired
    private XianyuClaudeSessionMapper sessionMapper;

    @Autowired
    private XianyuClaudeSessionMessageMapper messageMapper;

    @Autowired
    private ClaudeSessionService sessionService;

    @Autowired
    private ClaudeSkillConfig skillConfig;

    /** 每 5 分钟扫描一次 */
    @Scheduled(fixedDelay = 5 * 60 * 1000L, initialDelay = 3 * 60 * 1000L)
    public void compress() {
        try {
            // 1. 拉取全部 session（量小：30 分钟 TTL，活会话数量有限）
            List<XianyuClaudeSession> sessions = sessionMapper.selectList(null);
            int compressedCount = 0;
            for (XianyuClaudeSession session : sessions) {
                int maxMessages = resolveMaxMessages(session);
                int keepCount = Math.max(2, maxMessages / 2);
                int currentCount = messageMapper.selectCount(
                        new LambdaQueryWrapper<XianyuClaudeSessionMessage>()
                                .eq(XianyuClaudeSessionMessage::getSessionId, session.getId())).intValue();
                if (currentCount > maxMessages) {
                    sessionService.compress(session.getId(), keepCount);
                    compressedCount++;
                }
            }
            if (compressedCount > 0) {
                log.info("[ClaudeSessionCompression] 压缩会话数: {}", compressedCount);
            }
        } catch (Exception e) {
            log.error("[ClaudeSessionCompression] 压缩异常", e);
        }
    }

    private int resolveMaxMessages(XianyuClaudeSession session) {
        // 简化：使用全局配置；如需按 skill 区分可读 cfg
        return Math.max(10, skillConfig.getSessionTtlMinutes());
    }
}