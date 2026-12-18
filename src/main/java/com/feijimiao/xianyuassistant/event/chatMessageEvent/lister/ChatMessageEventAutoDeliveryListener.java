package com.feijimiao.xianyuassistant.event.chatMessageEvent.lister;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.feijimiao.xianyuassistant.entity.XianyuGoodsOrder;
import com.feijimiao.xianyuassistant.entity.XianyuGoodsInfo;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageData;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageReceivedEvent;
import com.feijimiao.xianyuassistant.mapper.XianyuGoodsOrderMapper;
import com.feijimiao.xianyuassistant.mapper.XianyuGoodsInfoMapper;
import com.feijimiao.xianyuassistant.service.AutoDeliveryService;
import com.feijimiao.xianyuassistant.entity.XianyuGoodsConfig;
import com.feijimiao.xianyuassistant.mapper.XianyuGoodsConfigMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 自动发货事件监听器 —— 检测"买家已付款"消息 → 建订单记录 → 触发自动发货。
 *
 * <p><b>为什么在聊天消息事件里做发货</b>：闲鱼的"已付款待发货"会以一条 contentType=26 的
 * 聊天消息形式推给卖家。系统靠"消息类型 + 文案关键词"双重判定来发现订单，
 * 这意味着触发依赖闲鱼文案格式——平台话术变化会直接影响命中率（改判定前先对照真实样本）。
 *
 * <p><b>去重与幂等</b>：
 * <ul>
 *   <li>订单记录表上有唯一约束；重复投递（WebSocket 重连/事件重复）时 insert 抛
 *       "UNIQUE constraint failed"，被捕获后当"已处理"跳过，不会重复发货；</li>
 *   <li>因此 {@code createOrderRecord} 的返回值 null 有两种含义：写库失败 or 已处理过；
 *       两种都不继续发货，属于保守策略。</li>
 * </ul>
 *
 * <p><b>职责边界</b>：本类只做"事件过滤 + 建单"，真正发卡/发链接等动作在
 * {@link AutoDeliveryService#executeDelivery}（传 auto=true 表示由消息事件自动触发）。
 */
@Slf4j
@Component
public class ChatMessageEventAutoDeliveryListener {

    /** 订单记录表 Mapper：每命中一条付款消息就插一条待发货记录。 */
    @Autowired
    private XianyuGoodsOrderMapper orderMapper;

    /** 商品信息表：把消息里的闲鱼商品 ID（字符串）换成本系统商品主键（Long）。 */
    @Autowired
    private XianyuGoodsInfoMapper goodsInfoMapper;

    /** 商品配置表：判断该商品是否开启"自动发货"开关。 */
    @Autowired
    private XianyuGoodsConfigMapper goodsConfigMapper;

    /** 发货执行服务：真正执行发卡/发文本/发图片等动作（本类只负责触发）。 */
    @Autowired
    private AutoDeliveryService autoDeliveryService;

    /**
     * 处理消息事件：先过滤出"已付款待发货"的消息，再建单并发货。
     * 全程 try/catch，异常只记日志（异步监听器不能把异常抛给容器）。
     */
    @Async
    @EventListener
    public void handleChatMessageReceived(ChatMessageReceivedEvent event) {
        ChatMessageData message = event.getMessageData();
        Long accountId = message.getXianyuAccountId();

        log.info("【账号{}】[AutoDeliveryListener]收到事件: pnmId={}, contentType={}, xyGoodsId={}, sId={}, orderId={}",
                accountId, message.getPnmId(), message.getContentType(),
                message.getXyGoodsId(), message.getSId(), message.getOrderId());

        try {
            if (!isPaymentMessage(message)) {
                return;
            }

            if (message.getXyGoodsId() == null || message.getSId() == null) {
                log.warn("【账号{}】消息缺少商品ID或会话ID，无法触发自动发货: pnmId={}", accountId, message.getPnmId());
                return;
            }

            String buyerUserName = message.getSenderUserName();
            log.info("【账号{}】检测到已付款待发货消息: xyGoodsId={}, buyerUserId={}, orderId={}",
                    accountId, message.getXyGoodsId(), message.getSenderUserId(), message.getOrderId());

            // 1) 解析内部商品主键：xyGoodsId 是闲鱼侧字符串 ID，订单表存的是本系统 Long id。
            //    查不到说明该商品未同步进本系统 → 不发货（返回 null 后直接 return）。
            Long xianyuGoodsId = resolveXianyuGoodsId(accountId, message.getXyGoodsId());
            if (xianyuGoodsId == null) {
                return;
            }

            // 2) 商品级开关检查：xianyuAutoDeliveryOn 必须严格等于 1（null/0/其它都视为关闭）。
            //    用 !Integer.valueOf(1).equals(...) 风格写是为了防拆箱 NPE；这里手动判 null 同理。
            XianyuGoodsConfig goodsConfig = goodsConfigMapper.selectByAccountAndGoodsId(accountId, message.getXyGoodsId());
            if (goodsConfig == null || goodsConfig.getXianyuAutoDeliveryOn() == null || goodsConfig.getXianyuAutoDeliveryOn() != 1) {
                log.info("【账号{}】商品未开启自动发货，跳过: xyGoodsId={}", accountId, message.getXyGoodsId());
                return;
            }

            // 3) 建订单记录（state=0, confirmState=0）：唯一约束保证同一条付款消息只会建一次单。
            Long recordId = createOrderRecord(accountId, xianyuGoodsId, message);
            if (recordId == null) {
                return;
            }

            // 4) 触发发货：最后一个参数 true 表示"自动触发"（区别于手动补发），
            //    服务内部可能据此走不同的日志/风控/通知路径。
            autoDeliveryService.executeDelivery(
                    recordId, accountId, message.getXyGoodsId(), message.getSId(),
                    message.getOrderId(), buyerUserName, true);

        } catch (Exception e) {
            log.error("【账号{}】处理自动发货异常: pnmId={}", accountId, message.getPnmId(), e);
        }
    }

    /**
     * 判定是否"已付款待发货"：contentType 必须为 26，且文案包含固定话术之一。
     * 文案两种写法对应闲鱼不同端/不同版本的措辞，缺一个都会漏单。
     */
    private boolean isPaymentMessage(ChatMessageData message) {
        if (message.getContentType() == null || message.getContentType() != 26) {
            return false;
        }
        if (message.getMsgContent() == null) {
            return false;
        }
        return message.getMsgContent().contains("[已付款，待发货]")
                || message.getMsgContent().contains("[我已付款，等待你发货]");
    }

    private Long resolveXianyuGoodsId(Long accountId, String xyGoodsId) {
        QueryWrapper<XianyuGoodsInfo> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("xy_good_id", xyGoodsId);
        queryWrapper.eq("xianyu_account_id", accountId);
        XianyuGoodsInfo goodsInfo = goodsInfoMapper.selectOne(queryWrapper);
        if (goodsInfo == null) {
            log.warn("【账号{}】未找到商品信息: xyGoodsId={}", accountId, xyGoodsId);
            return null;
        }
        return goodsInfo.getId();
    }

    /**
     * 创建订单记录并返回主键。
     *
     * <p>幂等说明：表上有唯一约束（pnmId/orderId 维度，具体见 schema）。
     * 重复消息会触发 UNIQUE 约束异常，这里识别异常文本后当作"已处理过"返回 null；
     * 其它异常则包成 RuntimeException 抛出（由外层监听器 catch 记 error 日志）。
     * 注意：依赖 SQLite 的英文错误串 "UNIQUE constraint failed" 做判定，换数据库后需同步调整。
     */
    private Long createOrderRecord(Long accountId, Long xianyuGoodsId, ChatMessageData message) {
        XianyuGoodsOrder record = new XianyuGoodsOrder();
        record.setXianyuAccountId(accountId);
        record.setXianyuGoodsId(xianyuGoodsId);
        record.setXyGoodsId(message.getXyGoodsId());
        record.setPnmId(message.getPnmId());
        record.setBuyerUserId(message.getSenderUserId());
        record.setBuyerUserName(message.getSenderUserName());
        record.setSid(message.getSId());
        record.setOrderId(message.getOrderId());
        record.setContent(null);
        record.setState(0);
        record.setConfirmState(0);

        try {
            int result = orderMapper.insert(record);
            if (result > 0) {
                log.info("【账号{}】✅ 创建订单记录成功: recordId={}, orderId={}", accountId, record.getId(), message.getOrderId());
                return record.getId();
            } else {
                log.error("【账号{}】❌ 创建订单记录失败: pnmId={}, orderId={}", accountId, message.getPnmId(), message.getOrderId());
                return null;
            }
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("UNIQUE constraint failed")) {
                log.info("【账号{}】消息已处理过，跳过: pnmId={}, xyGoodsId={}", accountId, message.getPnmId(), message.getXyGoodsId());
                return null;
            }
            throw new RuntimeException("创建订单记录失败", e);
        }
    }
}
