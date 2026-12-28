package com.feijimiao.xianyuassistant.controller;

import com.feijimiao.xianyuassistant.common.ResultObject;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageData;
import com.feijimiao.xianyuassistant.event.chatMessageEvent.ChatMessageReceivedEvent;
import com.feijimiao.xianyuassistant.service.AccountService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * 测试辅助 Controller：模拟买家消息
 *
 * <p>手工构造 ChatMessageData 并通过 ApplicationEventPublisher 广播
 * {@link ChatMessageReceivedEvent}，触发与真实 WS 消息完全一致的 listener 链路
 * （AutoDelivery / Claude Skill / AutoReply 等全部会消费）。</p>
 *
 * <p><b>仅用于开发自测 / 链路验证</b>：不发送真实 WS 消息，不改 buyer-cli-binding。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/test")
public class TestSimulateController {

    @Autowired
    private ApplicationEventPublisher publisher;

    @Autowired
    private AccountService accountService;

    @PostMapping("/simulate-buyer-message")
    public ResultObject<Map<String, Object>> simulateBuyerMessage(@RequestBody Map<String, Object> req) {
        Long accountId = req.get("accountId") == null ? null : ((Number) req.get("accountId")).longValue();
        String xyGoodsId = (String) req.get("xyGoodsId");
        String buyerUserId = (String) req.get("buyerUserId");
        String buyerUserName = (String) req.get("buyerUserName");
        String content = (String) req.get("content");

        if (accountId == null) return ResultObject.failed("accountId 必填");
        if (xyGoodsId == null || xyGoodsId.isBlank()) return ResultObject.failed("xyGoodsId 必填");
        if (buyerUserId == null || buyerUserId.isBlank()) return ResultObject.failed("buyerUserId 必填");
        if (content == null || content.isBlank()) content = "你好";

        // 卖家自检：买家 userId 必须 ≠ 账号自身 userId
        String ownUserId = accountService.getXianyuUserId(accountId);
        if (ownUserId != null && ownUserId.equals(buyerUserId)) {
            return ResultObject.failed("buyerUserId 不能等于该账号自身 userId(" + ownUserId + ")");
        }

        ChatMessageData m = new ChatMessageData();
        m.setXianyuAccountId(accountId);
        m.setContentType(1); // 用户消息
        m.setMsgContent(content);
        m.setSenderUserId(buyerUserId);
        m.setSenderUserName(buyerUserName != null ? buyerUserName : "测试买家-" + buyerUserId);
        m.setXyGoodsId(xyGoodsId);
        m.setSId("test-sid-" + UUID.randomUUID());
        m.setPnmId("test-pnm-" + System.currentTimeMillis());
        m.setMessageTime(System.currentTimeMillis());
        m.setLwp("/chatMessage");
        m.setCompleteMsg("{\"simulate\":true,\"buyer\":\"" + buyerUserId + "\",\"content\":\"" + content.replace("\"", "\\\"") + "\"}");

        publisher.publishEvent(new ChatMessageReceivedEvent(this, m));
        log.info("[TestSimulate] 已发布模拟买家消息: accountId={}, xyGoodsId={}, buyerUserId={}, content='{}'",
                accountId, xyGoodsId, buyerUserId, content);

        Map<String, Object> echo = Map.of(
                "ok", true,
                "pnmId", m.getPnmId(),
                "sId", m.getSId(),
                "hint", "事件已异步广播，Claude 调用后台线程执行，3~10s 后查 xianyu_claude_session 表"
        );
        return ResultObject.success(echo);
    }
}