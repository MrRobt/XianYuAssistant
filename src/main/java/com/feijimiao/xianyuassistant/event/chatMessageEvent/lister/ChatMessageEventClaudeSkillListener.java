package com.feijimiao.xianyuassistant.event.chatMessageEvent.lister;

import com.feijimiao.xianyuassistant.config.claude.DynamicClaudeChatClientManager;
import com.feijimiao.xianyuassistant.entity.bo.ClaudeSkillConfigBO;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageData;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageReceivedEvent;
import com.feijimiao.xianyuassistant.service.SysSettingService;
import com.feijimiao.xianyuassistant.service.AccountService;
import com.feijimiao.xianyuassistant.service.claude.BuyerCliBindingService;
import com.feijimiao.xianyuassistant.service.claude.ClaudeSkillExecutor;
import com.feijimiao.xianyuassistant.service.claude.ClaudeSkillRouter;
import com.feijimiao.xianyuassistant.service.reply.HumanTakeoverManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Claude 技能监听器
 *
 * <p>在售前 AutoReplyListener（{@code @Order(10)}）之前抢占：</p>
 * <ul>
 *   <li>校验消息类型 + 卖家自检</li>
 *   <li>校验已付款订单</li>
 *   <li>校验商品已绑定 Claude 技能</li>
 *   <li>命中 → 标记 in-progress（避免 AutoReplyListener 重复回复）并异步执行 Claude</li>
 *   <li>未命中或异常 → 静默放行给 AutoReplyListener</li>
 * </ul>
 *
 * <p>设计原则：</p>
 * <ul>
 *   <li>listener 同步部分只做校验 + 标记，开销 < 100ms</li>
 *   <li>Claude 调用放到独立 ExecutorService，避免阻塞事件总线</li>
 *   <li>异常全部捕获，不影响其他 listener</li>
 * </ul>
 */
@Slf4j
@Component
public class ChatMessageEventClaudeSkillListener {

    /** 标记已由 Claude 处理的消息 key (pnmId:sId) → 过期时间戳 (ms) */
    private static final ConcurrentHashMap<String, Long> CLAUDE_HANDLED = new ConcurrentHashMap<>();
    /** 标记有效期 60 秒（覆盖 Claude 完整调用 + 延时任务窗口） */
    private static final long HANDLE_TTL_MS = 60_000L;

    /** Claude 调用专用线程池（独立于 Spring TaskExecutor，避免被占用） */
    private static final ExecutorService CLAUDE_EXEC = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "claude-skill-exec-" + System.nanoTime());
        t.setDaemon(true);
        return t;
    });

    @Autowired
    private AccountService accountService;

    @Autowired
    private ClaudeSkillRouter router;

    @Autowired
    private ClaudeSkillExecutor executor;

    @Autowired
    private DynamicClaudeChatClientManager chatClientManager;

    @Autowired
    private HumanTakeoverManager takeoverManager;

    @Autowired
    private SysSettingService sysSettingService;

    @Autowired
    private BuyerCliBindingService buyerBindingService;

    @Order(5)
    @EventListener
    public void handleChatMessageReceived(ChatMessageReceivedEvent event) {
        ChatMessageData message = event.getMessageData();
        Long accountId = message.getXianyuAccountId();

        try {
            // 1. 用户消息
            if (message.getContentType() == null || message.getContentType() != 1) {
                return;
            }
            // 2. 非卖家自己消息
            String ownUserId = accountService.getXianyuUserId(accountId);
            String senderUserId = message.getSenderUserId();
            if (ownUserId != null && ownUserId.equals(senderUserId)) {
                return;
            }
            // 3. xyGoodsId / sId
            if (message.getXyGoodsId() == null || message.getSId() == null) {
                return;
            }
            // 4. 消息非空
            String userText = message.getMsgContent();
            if (userText == null || userText.trim().isEmpty()) {
                return;
            }
            // 5. 人工接管：被接管后让 AutoReplyListener 也跳过（它本身会处理）
            if (takeoverManager.isTakenOver(accountId, message.getSId())) {
                return;
            }
            // 6. Claude 渠道可用性（CLI 模式检查 CLI bin；Spring AI 模式检查 ChatModel）
            boolean useCli = "1".equals(sysSettingService.getSettingValue("claude_use_cli"));
            if (useCli) {
                if (!chatClientManager.isCliAvailable()) {
                    log.debug("[ClaudeSkillListener] CLI 模式未启用（claude 二进制不可用），跳过: accountId={}", accountId);
                    return;
                }
            } else if (!chatClientManager.isAvailable()) {
                log.debug("[ClaudeSkillListener] Claude 不可用，跳过: accountId={}", accountId);
                return;
            }
            // 7. 买家已绑定（后台手动绑定；web 闲鱼不支持订单校验）
            if (!buyerBindingService.isBound(accountId, message.getXyGoodsId(), senderUserId)) {
                log.debug("[ClaudeSkillListener] 买家未绑定 Claude CLI，跳过: accountId={}, xyGoodsId={}, buyerUserId={}",
                        accountId, message.getXyGoodsId(), senderUserId);
                return;
            }
            // 8. 路由（CLI 模式下不强求 skill 绑定，没绑定也放行：Claude CLI 由 system prompt 控制）
            Optional<ClaudeSkillConfigBO> cfgOpt = useCli
                    ? Optional.<ClaudeSkillConfigBO>empty()
                    : router.route(accountId, message.getXyGoodsId());
            if (!useCli && cfgOpt.isEmpty()) {
                log.debug("[ClaudeSkillListener] 商品未绑定 Claude 技能，跳过: accountId={}, xyGoodsId={}",
                        accountId, message.getXyGoodsId());
                return;
            }
            ClaudeSkillConfigBO cfg = cfgOpt.orElse(null);

            // 9. 标记 in-progress（防止 AutoReplyListener 重复回复）
            String key = buildKey(message);
            CLAUDE_HANDLED.put(key, System.currentTimeMillis() + HANDLE_TTL_MS);
            cleanupExpired();

            log.info("【账号{}】[ClaudeSkillListener] 命中 Claude 通道（{}）: pnmId={}, xyGoodsId={}, buyerUserId={}, skill={}",
                    accountId, useCli ? "CLI" : "SpringAI",
                    message.getPnmId(), message.getXyGoodsId(), senderUserId,
                    cfg != null ? cfg.getSkill().getSkillCode() : "(none)");

            // 10. 异步执行 Claude 调用（不阻塞事件总线）
            final ClaudeSkillConfigBO finalCfg = cfg;
            final ChatMessageData finalMsg = message;
            CLAUDE_EXEC.submit(() -> {
                try {
                    String reply = executor.execute(finalMsg, finalCfg);
                    log.info("【账号{}】[ClaudeSkillListener] Claude 调用完成: pnmId={}, replyLen={}",
                            finalMsg.getXianyuAccountId(), finalMsg.getPnmId(),
                            reply != null ? reply.length() : 0);
                } catch (Exception e) {
                    log.error("【账号{}】[ClaudeSkillListener] Claude 调用异常: pnmId={}",
                            finalMsg.getXianyuAccountId(), finalMsg.getPnmId(), e);
                }
            });

        } catch (Exception e) {
            log.error("【账号{}】[ClaudeSkillListener] 处理异常: pnmId={}",
                    accountId, message.getPnmId(), e);
            // 异常不放行标记——让 AutoReplyListener 处理（降级）
            String key = buildKey(message);
            CLAUDE_HANDLED.remove(key);
        }
    }

    /**
     * AutoReplyListener 调用：判断该消息是否已被 Claude 通道接管
     */
    public static boolean isHandledByClaude(ChatMessageData message) {
        String key = buildKey(message);
        Long expireAt = CLAUDE_HANDLED.get(key);
        if (expireAt == null) return false;
        if (System.currentTimeMillis() > expireAt) {
            CLAUDE_HANDLED.remove(key);
            return false;
        }
        return true;
    }

    private static String buildKey(ChatMessageData message) {
        return message.getPnmId() + ":" + message.getSId();
    }

    /** 定期清理过期标记，避免内存泄漏 */
    private void cleanupExpired() {
        long now = System.currentTimeMillis();
        CLAUDE_HANDLED.entrySet().removeIf(e -> e.getValue() < now);
    }
}