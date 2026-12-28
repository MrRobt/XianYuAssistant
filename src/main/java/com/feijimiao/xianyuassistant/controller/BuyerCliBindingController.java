package com.feijimiao.xianyuassistant.controller;

import com.feijimiao.xianyuassistant.common.ResultObject;
import com.feijimiao.xianyuassistant.mapper.XianyuChatMessageMapper;
import com.feijimiao.xianyuassistant.service.AccountService;
import com.feijimiao.xianyuassistant.service.claude.BuyerCliBindingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 买家 CLI 绑定 Controller
 * 后台手动绑定 (账号, 商品, 买家) → 启用 Claude CLI 自动接待
 * 替代原 PaymentValidator 方案（web 闲鱼不支持查询卖出订单）
 */
@Slf4j
@RestController
@RequestMapping("/api/buyer-cli-binding")
public class BuyerCliBindingController {

    @Autowired
    private BuyerCliBindingService service;

    @Autowired
    private XianyuChatMessageMapper chatMessageMapper;

    @Autowired
    private AccountService accountService;

    /**
     * 候选买家列表：从 xianyu_chat_message 聚合某账号下历史聊过的买家，
     * 自动排除已绑定的，让用户不用手填 userId。
     */
    @PostMapping("/candidates")
    public ResultObject<List<Map<String, Object>>> candidates(@RequestBody Map<String, Object> req) {
        Long accountId = req.get("accountId") == null ? null : ((Number) req.get("accountId")).longValue();
        String xyGoodsId = (String) req.get("xyGoodsId");
        if (accountId == null) return ResultObject.failed("accountId 必填");

        String ownUserId = accountService.getXianyuUserId(accountId);
        List<XianyuChatMessageMapper.BuyerCandidate> raw =
                chatMessageMapper.aggregateCandidates(accountId, xyGoodsId, ownUserId);
        if (raw == null || raw.isEmpty()) return ResultObject.success(new ArrayList<>());

        // 过滤已绑定的（含启用和禁用）
        Set<String> boundKeys = new HashSet<>();
        List<BuyerCliBindingService.Binding> all = service.list(accountId, xyGoodsId);
        if (all != null) {
            for (BuyerCliBindingService.Binding b : all) {
                boundKeys.add(b.xyGoodsId + "::" + b.buyerUserId);
            }
        }

        List<Map<String, Object>> result = raw.stream()
                .filter(c -> c.senderUserId != null && c.xyGoodsId != null)
                .filter(c -> !boundKeys.contains(c.xyGoodsId + "::" + c.senderUserId))
                .map(c -> {
                    Map<String, Object> m = new java.util.HashMap<>();
                    m.put("xyGoodsId", c.xyGoodsId);
                    m.put("buyerUserId", c.senderUserId);
                    m.put("buyerUserName", c.senderUserName == null ? "" : c.senderUserName);
                    m.put("lastMessageTime", c.lastMessageTime);
                    m.put("messageCount", c.messageCount);
                    return m;
                })
                .collect(Collectors.toList());

        return ResultObject.success(result);
    }

    /** 列出某账号某商品下所有绑定（accountId / xyGoodsId 任选） */
    @PostMapping("/list")
    public ResultObject<List<BuyerCliBindingService.Binding>> list(@RequestBody Map<String, Object> req) {
        Long accountId = req.get("accountId") == null ? null : ((Number) req.get("accountId")).longValue();
        String xyGoodsId = (String) req.get("xyGoodsId");
        return ResultObject.success(service.list(accountId, xyGoodsId));
    }

    /** 新增绑定（启用状态） */
    @PostMapping("/add")
    public ResultObject<BuyerCliBindingService.Binding> add(@RequestBody Map<String, Object> req) {
        Long accountId = req.get("accountId") == null ? null : ((Number) req.get("accountId")).longValue();
        String xyGoodsId = (String) req.get("xyGoodsId");
        String buyerUserId = (String) req.get("buyerUserId");
        String buyerUserName = (String) req.get("buyerUserName");
        String note = (String) req.get("note");
        if (accountId == null || xyGoodsId == null || buyerUserId == null
                || xyGoodsId.isBlank() || buyerUserId.isBlank()) {
            return ResultObject.failed("accountId / xyGoodsId / buyerUserId 必填");
        }
        return ResultObject.success(service.add(accountId, xyGoodsId, buyerUserId, buyerUserName, note));
    }

    /** 切换启用状态 */
    @PostMapping("/toggle")
    public ResultObject<?> toggle(@RequestBody Map<String, Object> req) {
        Long accountId = req.get("accountId") == null ? null : ((Number) req.get("accountId")).longValue();
        String xyGoodsId = (String) req.get("xyGoodsId");
        String buyerUserId = (String) req.get("buyerUserId");
        Integer enabled = req.get("enabled") == null ? null : ((Number) req.get("enabled")).intValue();
        if (accountId == null || xyGoodsId == null || buyerUserId == null || enabled == null) {
            return ResultObject.failed("accountId / xyGoodsId / buyerUserId / enabled 必填");
        }
        boolean ok = service.toggle(accountId, xyGoodsId, buyerUserId, enabled);
        return ok ? ResultObject.success(null) : ResultObject.failed("未找到该绑定");
    }

    /** 删除绑定 */
    @PostMapping("/delete")
    public ResultObject<?> delete(@RequestBody Map<String, Object> req) {
        Long accountId = req.get("accountId") == null ? null : ((Number) req.get("accountId")).longValue();
        String xyGoodsId = (String) req.get("xyGoodsId");
        String buyerUserId = (String) req.get("buyerUserId");
        if (accountId == null || xyGoodsId == null || buyerUserId == null) {
            return ResultObject.failed("accountId / xyGoodsId / buyerUserId 必填");
        }
        boolean ok = service.delete(accountId, xyGoodsId, buyerUserId);
        return ok ? ResultObject.success(null) : ResultObject.failed("未找到该绑定");
    }
}
