package com.feijimiao.xianyuassistant.event.chatMessageEvent.lister;

import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageData;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageReceivedEvent;
import com.feijimiao.xianyuassistant.service.AccountService;
import com.feijimiao.xianyuassistant.service.AutoReplyDelayService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 人工干预事件监听器 —— 检测"卖家在闲鱼 APP 里手动回复" → 标记会话人工接管、暂停 AI 自动回复。
 *
 * <p><b>识别逻辑（容易踩坑）</b>：卖家手动回复在协议里同样是一条 contentType=1 的"用户消息"，
 * 唯一区别是 {@code senderUserId == 本账号闲鱼 userId}。因此这里与 AutoReplyListener 正好相反：
 * <ul>
 *   <li>本监听器只处理"自己发的"消息 → 触发接管；</li>
 *   <li>AutoReplyListener 只处理"不是自己发的"消息 → 触发自动回复。</li>
 * </ul>
 * 两者共享同一个事件，靠 senderUserId 是否等于 ownUserId 分工。
 *
 * <p><b>@Order(1) 无 @Async</b>：同步、在发布线程里最先执行——保证在自动回复监听器判断"是否被接管"
 * 之前，接管状态已经写入。若改成 @Async 或更大 @Order，会出现"卖家刚回完，AI 又自动回一条"的竞态。
 *
 * <p><b>真正的接管写入</b>在 {@code AutoReplyDelayService.recordSellerManualReply}：
 * 它会检查人工干预开关、标记接管、并取消该会话待执行的延迟自动回复任务。
 */
@Slf4j
@Component
public class ChatMessageEventHumanInterventionListener {

    /** 延迟回复服务：负责取消待执行任务 + 记录卖家手动回复（触发接管）。 */
    @Autowired
    private AutoReplyDelayService autoReplyDelayService;

    /** 账号服务：取本账号的闲鱼 userId 用于判断发送者是不是卖家自己。 */
    @Autowired
    private AccountService accountService;

    /**
     * 处理聊天消息接收事件 - 检测卖家手动回复并触发人工接管。
     * 全程 try/catch，避免影响同一事件的其他监听器/发布方线程。
     *
     * @param event 聊天消息接收事件
     */
    @Order(1)
    @EventListener
    public void handleChatMessageReceived(ChatMessageReceivedEvent event) {
        ChatMessageData message = event.getMessageData();

        try {
            // 1. 只处理用户消息（contentType=1）
            if (message.getContentType() == null || message.getContentType() != 1) {
                return;
            }

            // 2. 判断是否为自己发送的消息（卖家手动回复）
            String senderUserId = message.getSenderUserId();
            String ownUserId = accountService.getXianyuUserId(message.getXianyuAccountId());

            if (senderUserId == null || ownUserId == null || !senderUserId.equals(ownUserId)) {
                if (senderUserId != null && ownUserId != null) {
                    log.warn("【账号{}】senderUserId与ownUserId不匹配，卖家回复可能未被识别: senderUserId={}, ownUserId={}, sId={}",
                            message.getXianyuAccountId(), senderUserId, ownUserId, message.getSId());
                }
                return;
            }

            // 3. 检查是否有商品ID和会话ID
            if (message.getXyGoodsId() == null || message.getSId() == null) {
                log.debug("【账号{}】卖家手动回复缺少商品ID或会话ID，跳过人工接管: pnmId={}",
                        message.getXianyuAccountId(), message.getPnmId());
                return;
            }

            log.info("【账号{}】[HumanInterventionListener]检测到卖家手动回复，触发人工接管: xyGoodsId={}, sId={}, content={}",
                    message.getXianyuAccountId(), message.getXyGoodsId(), message.getSId(), message.getMsgContent());

            // 4. 触发人工接管（内部会检查人工干预开关、标记接管、取消待执行延时任务）
            autoReplyDelayService.recordSellerManualReply(
                    message.getXianyuAccountId(),
                    message.getXyGoodsId(),
                    message.getSId()
            );

        } catch (Exception e) {
            log.error("【账号{}】处理人工干预事件异常: pnmId={}",
                    message.getXianyuAccountId(), message.getPnmId(), e);
        }
    }
}
