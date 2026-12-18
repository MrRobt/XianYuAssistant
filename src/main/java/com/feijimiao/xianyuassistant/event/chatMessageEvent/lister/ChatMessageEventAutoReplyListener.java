package com.feijimiao.xianyuassistant.event.chatMessageEvent.lister;

import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageData;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageReceivedEvent;
import com.feijimiao.xianyuassistant.service.AccountService;
import com.feijimiao.xianyuassistant.service.AutoReplyDelayService;
import com.feijimiao.xianyuassistant.service.AutoReplyService;
import com.feijimiao.xianyuassistant.service.reply.HumanTakeoverManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 自动回复事件监听器 —— 买家消息 → 延迟 N 秒后自动回复。
 *
 * <p><b>为什么不是"收到就立刻回"而是"延迟任务"</b>：
 * 真实买家通常连发多条（"在吗""这个还有货吗""能便宜点吗"）。若每条都立刻回，会刷屏且上下文割裂。
 * 这里把所有条件检查通过的消息丢给 {@code AutoReplyDelayService.submitDelayTask(message)}，
 * 同一会话内新消息会取消旧任务、重新计时（debounce），只对最后一轮连续消息回复一次。
 *
 * <p><b>执行顺序与并发</b>：
 * <ul>
 *   <li>{@code @Order(10)} 数值大 = 后执行；它排在 {@code HumanInterventionListener}(@Order 1) 之后，
 *       确保"卖家刚手动回复"能在自动回复判断前先把会话标记为人工接管；</li>
 *   <li>{@code @Async} 跑在独立线程，异常必须自己 catch，不能影响 WebSocket 收包线程；</li>
 *   <li>注意 @Order 对 @Async 监听器只保证"提交到各自线程池"的顺序，不保证执行完成顺序；
 *       真正的互斥由 {@code HumanTakeoverManager} / 延迟任务内部的取消机制保证。</li>
 * </ul>
 *
 * <p><b>过滤顺序（任何一条不满足直接 return）</b>：
 * 非用户消息 → 自己发的 → 缺商品/会话 ID → 空内容 → 已被人工接管 → 商品未开自动回复开关 → 提交延迟任务。
 * 这些检查都是"便宜的前置判断"，尽量放在昂贵的 AI 调用之前。
 *
 * @author IAMLZY
 * @date 2026/4/22
 */
@Slf4j
@Component
public class ChatMessageEventAutoReplyListener {
    
    /** 管理"延迟自动回复"任务：submitDelayTask 内部负责同会话旧任务取消与重新计时。 */
    @Autowired
    private AutoReplyDelayService autoReplyDelayService;
    
    /** 用来取账号自己的闲鱼 userId，区分消息是买家发的还是卖家自己（含手机 APP 手动）发的。 */
    @Autowired
    private AccountService accountService;
    
    /** 查商品级开关：该商品是否允许自动回复。 */
    @Autowired
    private AutoReplyService autoReplyService;

    /** 人工接管状态管理器：卖家手动回复后会标记会话在一段时间内不自动回复。 */
    @Autowired
    private HumanTakeoverManager takeoverManager;
    
    /**
     * 处理聊天消息接收事件 - 判断并触发自动回复。
     *
     * <p>整个方法体被 try/catch 包住：任何异常只记日志不外抛——
     * 异步监听器抛出的异常不会有人接，只会污染线程池/日志。
     *
     * @param event 聊天消息接收事件
     */
    @Order(10)  // 优先级较低，确保在 HumanInterventionListener 之后执行
    @Async
    @EventListener
    public void handleChatMessageReceived(ChatMessageReceivedEvent event) {
        ChatMessageData message = event.getMessageData();

        log.info("【账号{}】[AutoReplyListener]收到ChatMessageReceivedEvent事件: pnmId={}, contentType={}, senderUserId={}, msgContent={}, xyGoodsId={}, sId={}", 
                message.getXianyuAccountId(), message.getPnmId(), message.getContentType(),
                message.getSenderUserId(), message.getMsgContent(), message.getXyGoodsId(), message.getSId());
        
        try {
            // 1. 判断是否为用户消息（contentType=1）
            if (message.getContentType() == null || message.getContentType() != 1) {
                log.debug("【账号{}】[AutoReplyListener]非用户消息，跳过: contentType={}", 
                        message.getXianyuAccountId(), message.getContentType());
                return;
            }
            
            // 2. 判断是否为自己发送的消息
            String senderUserId = message.getSenderUserId();
            String ownUserId = accountService.getXianyuUserId(message.getXianyuAccountId());
            
            log.info("【账号{}】[AutoReplyListener]消息发送者判断: senderUserId={}, ownUserId={}, equals={}", 
                    message.getXianyuAccountId(), senderUserId, ownUserId, 
                    (senderUserId != null && ownUserId != null && senderUserId.equals(ownUserId)));
            
            if (senderUserId != null && ownUserId != null && senderUserId.equals(ownUserId)) {
                log.info("【账号{}】[AutoReplyListener]自己发送的消息，跳过自动回复: senderUserId={}, ownUserId={}", 
                        message.getXianyuAccountId(), senderUserId, ownUserId);
                return;
            }
            
            // 3. 检查是否有商品ID和会话ID
            if (message.getXyGoodsId() == null || message.getSId() == null) {
                log.debug("【账号{}】消息缺少商品ID或会话ID，跳过自动回复: pnmId={}", 
                        message.getXianyuAccountId(), message.getPnmId());
                return;
            }
            
            // 4. 检查消息内容是否为空
            if (message.getMsgContent() == null || message.getMsgContent().trim().isEmpty()) {
                log.debug("【账号{}】消息内容为空，跳过自动回复: pnmId={}", 
                        message.getXianyuAccountId(), message.getPnmId());
                return;
            }
            
            // 5. 检查会话是否已被人工接管：
            //    这是"卖家刚刚在别处手动回了"的短期状态（由 HumanInterventionListener 写入）。
            //    注意这里用 accountId + sId 两个维度定位，不同账号的同名会话不会互相影响。
            if (message.getSId() != null && takeoverManager.isTakenOver(message.getXianyuAccountId(), message.getSId())) {
                log.info("【账号{}】会话已被人工接管，跳过自动回复: sId={}", 
                        message.getXianyuAccountId(), message.getSId());
                return;
            }
            
            // 7. 检查商品是否开启自动回复开关（注释编号跳过 6 是历史遗留，不影响逻辑）
            //    开关粒度是"账号 + 商品"：同一账号下不同商品可分别开关。
            if (!autoReplyService.isAutoReplyEnabled(message.getXianyuAccountId(), message.getXyGoodsId())) {
                log.info("【账号{}】商品未开启自动回复开关，跳过: xyGoodsId={}", 
                        message.getXianyuAccountId(), message.getXyGoodsId());
                return;
            }
            
            log.info("【账号{}】检测到用户消息（非自己发送），提交延时回复任务: xyGoodsId={}, sId={}, content={}", 
                    message.getXianyuAccountId(), message.getXyGoodsId(), 
                    message.getSId(), message.getMsgContent());
            
            // 8. 提交延时任务（N 秒后执行自动回复）
            //    debounce：同一会话已有待执行任务时，service 内部会先取消旧任务再提交新任务，
            //    所以连续多条消息最终只触发一次（以最后一条为上下文起点）。
            autoReplyDelayService.submitDelayTask(message);
            
        } catch (Exception e) {
            log.error("【账号{}】处理自动回复事件异常: pnmId={}", 
                    message.getXianyuAccountId(), message.getPnmId(), e);
        }
    }
}
