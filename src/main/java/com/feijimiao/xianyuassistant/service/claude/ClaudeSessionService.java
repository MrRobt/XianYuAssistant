package com.feijimiao.xianyuassistant.service.claude;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.feijimiao.xianyuassistant.config.claude.ClaudeSkillConfig;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSession;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSessionMessage;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSessionMapper;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSessionMessageMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Claude 会话生命周期管理
 * 负责 session 的创建、加载、TTL 续期、压缩与销毁
 */
@Slf4j
@Service
public class ClaudeSessionService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    /** 会话硬上限：7 天 */
    private static final long HARD_LIMIT_DAYS = 7;

    @Autowired
    private XianyuClaudeSessionMapper sessionMapper;

    @Autowired
    private XianyuClaudeSessionMessageMapper messageMapper;

    @Autowired
    private ClaudeSkillConfig skillConfig;

    /**
     * 获取或创建会话
     */
    public XianyuClaudeSession getOrCreate(String sessionKey, Long accountId, String xyGoodsId,
                                           String buyerUserId, Long skillId, String skillCode) {
        XianyuClaudeSession existing = sessionMapper.selectByKey(sessionKey);
        if (existing != null) {
            // 检查硬上限
            if (existing.getCreatedAt() != null) {
                try {
                    LocalDateTime createdAt = LocalDateTime.parse(existing.getCreatedAt(), FORMATTER);
                    if (createdAt.plusDays(HARD_LIMIT_DAYS).isBefore(LocalDateTime.now())) {
                        log.info("[ClaudeSession] 会话超过 7 天硬上限，重建: sessionKey={}", sessionKey);
                        sessionMapper.deleteById(existing.getId());
                        // 级联删除明细
                        messageMapper.delete(new LambdaQueryWrapper<XianyuClaudeSessionMessage>()
                                .eq(XianyuClaudeSessionMessage::getSessionId, existing.getId()));
                        existing = null;
                    }
                } catch (Exception ignored) {}
            }
            if (existing != null) {
                return existing;
            }
        }

        XianyuClaudeSession session = new XianyuClaudeSession();
        session.setSessionKey(sessionKey);
        session.setXianyuAccountId(accountId);
        session.setXyGoodsId(xyGoodsId);
        session.setBuyerUserId(buyerUserId);
        session.setSkillId(skillId);
        session.setSkillCode(skillCode);
        session.setMessageCount(0);
        session.setTokenEstimate(0);
        String now = LocalDateTime.now().format(FORMATTER);
        session.setCreatedAt(now);
        session.setLastActiveAt(now);
        sessionMapper.insert(session);
        log.info("[ClaudeSession] 创建会话: sessionKey={}, id={}", sessionKey, session.getId());
        return session;
    }

    /**
     * 加载会话历史消息（最近 N 条）
     */
    public List<XianyuClaudeSessionMessage> loadHistory(Long sessionId, int limit) {
        return messageMapper.selectBySessionId(sessionId, limit);
    }

    /**
     * 保存 user / assistant 消息
     */
    public void saveMessage(Long sessionId, String role, String content, String toolCallId, String toolName) {
        XianyuClaudeSessionMessage msg = new XianyuClaudeSessionMessage();
        msg.setSessionId(sessionId);
        msg.setRole(role);
        msg.setContent(content);
        msg.setToolCallId(toolCallId);
        msg.setToolName(toolName);
        msg.setTokenEstimate(estimateTokens(content));
        msg.setCreatedAt(LocalDateTime.now().format(FORMATTER));
        messageMapper.insert(msg);
        // 滑动 last_active_at + message_count++
        sessionMapper.touch(sessionId);
    }

    /**
     * 加载最近的消息条数
     */
    public int countMessages(Long sessionId) {
        return messageMapper.selectCount(new LambdaQueryWrapper<XianyuClaudeSessionMessage>()
                .eq(XianyuClaudeSessionMessage::getSessionId, sessionId)).intValue();
    }

    /**
     * 压缩：保留最近 keepCount 条，删除更早的；并标记 compressed_at
     */
    public void compress(Long sessionId, int keepCount) {
        try {
            messageMapper.deleteOlderThan(sessionId, keepCount);
            XianyuClaudeSession update = new XianyuClaudeSession();
            update.setId(sessionId);
            update.setCompressedAt(LocalDateTime.now().format(FORMATTER));
            sessionMapper.updateById(update);
            log.info("[ClaudeSession] 压缩完成: sessionId={}, keepCount={}", sessionId, keepCount);
        } catch (Exception e) {
            log.error("[ClaudeSession] 压缩失败: sessionId={}", sessionId, e);
        }
    }

    /** 估算 token：粗略按字符数 / 4（中英文混合） */
    private int estimateTokens(String content) {
        if (content == null || content.isEmpty()) return 0;
        return Math.max(1, content.length() / 4);
    }

    public int getTtlMinutes() {
        return skillConfig.getSessionTtlMinutes();
    }
}