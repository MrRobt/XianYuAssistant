package com.feijimiao.xianyuassistant.event.chatMessageEvent.lister;

import com.feijimiao.xianyuassistant.entity.XianyuChatMessage;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageData;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageReceivedEvent;
import com.feijimiao.xianyuassistant.mapper.XianyuChatMessageMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 聊天消息落库监听器 —— 把每条 WebSocket 收到的消息异步存进 {@code xianyu_chat_message}。
 *
 * <p><b>为什么异步</b>：WebSocket 读线程必须尽快返回，否则心跳/后续消息会积压；
 * 写库慢不应拖慢收包。代价是：消息"收到"与"入库"有毫秒级延迟，
 * 依赖"库里有这条消息"的后续逻辑（如延迟自动回复）需考虑这个时间差。
 *
 * <p><b>去重</b>：先按 (accountId, pnmId) 查，存在就跳过；再兜底捕获
 * "UNIQUE constraint failed"（并发下查不到但插入冲突）。双重保险保证同一条消息只存一份。
 *
 * <p><b>字段映射</b>：用 {@code BeanUtils.copyProperties} 从 {@link ChatMessageData} 拷贝到实体，
 * 依赖同名字段；改 DTO 字段名时记得同步改实体，否则会静默丢字段。
 */
@Slf4j
@Component
public class ChatMessageEventSaveListener {
    
    /** 聊天消息表 Mapper。 */
    @Autowired
    private XianyuChatMessageMapper chatMessageMapper;
    
    /**
     * 处理聊天消息接收事件 - 保存消息到数据库。
     *
     * <p>注意 {@code BeanUtils.copyProperties} 在 try 之前执行：若 DTO 有字段类型与实体不兼容，
     * 会在进入 try 前抛异常并直接冒泡到 Spring 异步执行器（不会被本方法的 catch 捕获）。
     *
     * @param event 聊天消息接收事件
     */
    @Async
    @EventListener
    public void handleChatMessageReceived(ChatMessageReceivedEvent event) {
        ChatMessageData messageData = event.getMessageData();
        
        // 转换为数据库实体
        XianyuChatMessage message = new XianyuChatMessage();
        org.springframework.beans.BeanUtils.copyProperties(messageData, message);
        
        log.info("【账号{}】[SaveListener]收到ChatMessageReceivedEvent事件: pnmId={}, contentType={}, msgContent={}, orderId={}", 
                message.getXianyuAccountId(), message.getPnmId(), message.getContentType(), message.getMsgContent(), messageData.getOrderId());
        
        try {
            // 检查消息是否已存在（去重）
            XianyuChatMessage existing = chatMessageMapper.findByPnmId(
                    message.getXianyuAccountId(), message.getPnmId());
            
            if (existing != null) {
                log.info("【账号{}】[SaveListener]消息已存在，跳过保存: pnmId={}", 
                        message.getXianyuAccountId(), message.getPnmId());
                return;
            }
            
            // 保存消息到数据库
            int result = chatMessageMapper.insert(message);
            
            if (result > 0) {
                log.info("【账号{}】[SaveListener]消息保存成功: pnmId={}, id={}", 
                        message.getXianyuAccountId(), message.getPnmId(), message.getId());
            } else {
                log.error("【账号{}】[SaveListener]保存消息失败: pnmId={}", 
                        message.getXianyuAccountId(), message.getPnmId());
            }
            
        } catch (Exception e) {
            // 检查是否是唯一约束冲突（消息已存在）
            if (e.getMessage() != null && e.getMessage().contains("UNIQUE constraint failed")) {
                log.info("【账号{}】[SaveListener]消息ID冲突，跳过保存: pnmId={}", 
                        message.getXianyuAccountId(), message.getPnmId());
            } else {
                log.error("【账号{}】[SaveListener]异步保存消息异常: pnmId={}, error={}", 
                        message.getXianyuAccountId(), message.getPnmId(), e.getMessage(), e);
            }
        }
    }
}
