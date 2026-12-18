package com.feijimiao.xianyuassistant.event.chatMessageEvent;

import lombok.Data;

/**
 * 聊天消息数据对象 —— WebSocket 原始消息解析后的统一事件载荷。
 *
 * <p>字段分四组：
 * <ol>
 *   <li><b>归属</b>：{@code xianyuAccountId}（哪台闲鱼账号的连接收到的）；</li>
 *   <li><b>会话定位</b>：{@code pnmId}（消息唯一序号，用于落库去重）、{@code sId}（会话/聊天框）、
 *       {@code xyGoodsId}（商品）；</li>
 *   <li><b>消息体</b>：{@code contentType}、{@code msgContent}、{@code messageTime}、{@code completeMsg}；</li>
 *   <li><b>发送者</b>：{@code senderUserId}（与账号自己的闲鱼 userId 比对可区分"买家/卖家"）、
 *       {@code senderUserName}、客户端版本等。</li>
 * </ol>
 *
 * <p><b>contentType 语义（从各监听器用法反推）</b>：
 * <ul>
 *   <li>{@code 1} = 用户消息（普通聊天消息；买家发 or 卖家通过 APP 手动发都可能是 1）；</li>
 *   <li>{@code 26} = 已付款待发货类消息（自动发货监听器据此触发）；</li>
 *   <li>{@code 32} = 系统消息。</li>
 * </ul>
 * 这些是闲鱼私有协议常量，散落在代码里没有枚举——二次开发建议抽成常量/枚举，避免魔法数字。
 *
 * <p>注意：{@code lwp}、{@code pnmId}、{@code sId} 是协议原字段名（不是拼写错误），
 * 改字段名会破坏 {@code BeanUtils.copyProperties} 到实体与后续 SQL 的映射。
 */
@Data
public class ChatMessageData {
    
    /**
     * 消息ID
     */
    private Long id;
    
    /**
     * 闲鱼账号ID
     */
    private Long xianyuAccountId;
    
    /**
     * WebSocket消息类型
     */
    private String lwp;
    
    /**
     * 消息pnmid
     */
    private String pnmId;
    
    /**
     * 消息聊天框id
     */
    private String sId;
    
    /**
     * 消息类别，contentType=1用户消息，32系统消息
     */
    private Integer contentType;
    
    /**
     * 消息内容
     */
    private String msgContent;
    
    /**
     * 发送者用户名称
     */
    private String senderUserName;
    
    /**
     * 发送者用户id
     */
    private String senderUserId;
    
    /**
     * 发送者app版本
     */
    private String senderAppV;
    
    /**
     * 发送者系统版本
     */
    private String senderOsType;
    
    /**
     * 消息链接
     */
    private String reminderUrl;
    
    /**
     * 闲鱼商品ID
     */
    private String xyGoodsId;
    
    /**
     * 完整的消息体JSON
     */
    private String completeMsg;
    
    /**
     * 消息时间戳（毫秒）
     */
    private Long messageTime;
    
    /**
     * 订单ID（从消息中解析）
     */
    private String orderId;
}
