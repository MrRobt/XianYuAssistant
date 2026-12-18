package com.feijimiao.xianyuassistant.event.chatMessageEvent;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * 聊天消息接收事件（Spring ApplicationEvent）。
 *
 * <p><b>在整条链路里的位置</b>：WebSocket 收包 → 解析成 {@link ChatMessageData} →
 * 发布本事件（消息此时<b>尚未入库</b>）→ 各监听器并行（或按 @Order 串行）消费。
 *
 * <p><b>为什么用事件而不是直接调 Service</b>：
 * 一条消息到达后要做多件互相独立的事——落库、自动回复、自动发货、人工干预检测……
 * 如果都写在一个方法里，任何一步变慢/抛错都会拖垮整条链路（尤其 WebSocket 读线程不能阻塞）。
 * 用事件把它们拆成多个监听器后：
 * <ul>
 *   <li>监听器默认 @Async（不同线程池）互不阻塞、互不感知异常；</li>
 *   <li>新增能力只需再写一个 @EventListener，不改发布方；</li>
 *   <li>需要先后顺序时用 @Order（如人工干预 @Order(1) 必须先于自动回复 @Order(10) 标记接管）。</li>
 * </ul>
 *
 * <p><b>注意（文档与代码漂移）</b>：本 javadoc 历史里写的监听器名
 * "ChatMessagePersistenceListener / AutoDeliveryTriggerListener" 已过时，
 * 实际实现是 {@code lister/} 包下的 SaveListener / AutoDeliveryListener / AutoReplyListener /
 * HumanInterventionListener / ClaudeSkillListener。以代码为准。
 *
 * @author feijimiao
 * @since 1.0
 */
@Getter
public class ChatMessageReceivedEvent extends ApplicationEvent {
    
    /**
     * 解析后的聊天消息数据对象。
     *
     * <p>用独立 DTO 而不是数据库实体：事件是跨监听器共享的只读载荷，
     * 避免某个监听器改了实体字段影响另一个监听器，也避免事件层耦合表结构。
     */
    private final ChatMessageData messageData;
    
    /**
     * 构造函数。
     *
     * <p>Spring 事件要求 source 非空（用于事件溯源/过滤），这里传发布方 Service。
     * 注意：source 是 Object 引用，事件异步执行时发布方对象仍在内存中，
     * 不要在监听器里通过 getSource() 反向调用发布方的可变状态。
     *
     * @param source 事件源（通常是发布事件的 Service）
     * @param messageData 解析后的聊天消息数据对象
     */
    public ChatMessageReceivedEvent(Object source, ChatMessageData messageData) {
        super(source);
        this.messageData = messageData;
    }
}
