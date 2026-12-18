package com.feijimiao.xianyuassistant.service;

/**
 * WebSocket 服务接口 —— 管理"闲鱼账号 ↔ 消息服务器"的长连接与消息收发。
 *
 * <p>生命周期：每个闲鱼账号一条独立 WebSocket 连接。实现类负责：
 * 获取/刷新 accessToken → 建连 → 心跳保活 → 解析推送消息 → 发布 {@code ChatMessageReceivedEvent}；
 * 断线后需要时要能重连；收到发送指令时按闲鱼私有协议封装并等待服务端 ACK。
 *
 * <p><b>参数约定（易错）</b>：
 * <ul>
 *   <li>{@code cid}（会话 ID）与 {@code toId}（对方用户 ID）传参时<b>不带 {@code @goofish} 后缀</b>，
 *       实现内部拼接；传了带后缀的值会导致路由/鉴权失败。</li>
 *   <li>两套发送方法：不带 {@code WithResult} 的只表示"已提交发送"（乐观返回）；
 *       带 {@code WithResult} 的会等服务器响应（ACK）再返回 true/false，适合需要确认送达的场景。</li>
 *   <li>{@code startWebSocketWithToken} 用于扫码登录拿到 token 后由外部注入，
 *       与 {@code startWebSocket}（内部自行取 token）区分。</li>
 * </ul>
 */
public interface WebSocketService {
    
    /**
     * 启动WebSocket连接
     *
     * @param accountId 账号ID
     * @return 是否成功
     */
    boolean startWebSocket(Long accountId);
    
    /**
     * 使用手动提供的accessToken启动WebSocket连接
     *
     * @param accountId 账号ID
     * @param accessToken 手动提供的accessToken
     * @return 是否成功
     */
    boolean startWebSocketWithToken(Long accountId, String accessToken);
    
    /**
     * 停止WebSocket连接
     *
     * @param accountId 账号ID
     * @return 是否成功
     */
    boolean stopWebSocket(Long accountId);
    
    /**
     * 检查WebSocket连接状态
     *
     * @param accountId 账号ID
     * @return 是否已连接
     */
    boolean isConnected(Long accountId);
    
    /**
     * 停止所有WebSocket连接
     */
    void stopAllWebSockets();
    
    /**
     * 发送消息
     *
     * @param accountId 账号ID
     * @param cid 会话ID（不带@goofish后缀）
     * @param toId 接收方用户ID（不带@goofish后缀）
     * @param text 消息文本内容
     * @return 是否成功
     */
    boolean sendMessage(Long accountId, String cid, String toId, String text);
    
    /**
     * 发送消息并等待服务端响应结果
     *
     * @param accountId 账号ID
     * @param cid 会话ID
     * @param toId 接收方用户ID
     * @param text 消息文本内容
     * @return true=服务端返回200，false=失败
     */
    boolean sendMessageWithResult(Long accountId, String cid, String toId, String text);
    
    /**
     * 发送图片消息
     *
     * @param accountId 账号ID
     * @param cid 会话ID（不带@goofish后缀）
     * @param toId 接收方用户ID（不带@goofish后缀）
     * @param imageUrl 图片URL
     * @param width 图片宽度
     * @param height 图片高度
     * @return 是否成功
     */
    boolean sendImageMessage(Long accountId, String cid, String toId, String imageUrl, int width, int height);

    /**
     * 发送图片消息并等待服务端响应确认
     */
    boolean sendImageMessageWithResult(Long accountId, String cid, String toId, String imageUrl, int width, int height);
}
