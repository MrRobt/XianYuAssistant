package com.feijimiao.xianyuassistant.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.feijimiao.xianyuassistant.common.ResultObject;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSession;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSessionMessage;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSessionMapper;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSessionMessageMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Claude 会话查看 Controller
 *
 * <p>仅做只读查询，供运维查看售后对话历史（多轮会话）。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/claude-sessions")
public class ClaudeSessionController {

    @Autowired
    private XianyuClaudeSessionMapper sessionMapper;

    @Autowired
    private XianyuClaudeSessionMessageMapper messageMapper;

    /**
     * 分页列出会话，可按 accountId / xyGoodsId / buyerUserId 过滤
     */
    @PostMapping("/list")
    public ResultObject<Map<String, Object>> list(@RequestBody Map<String, Object> req) {
        long pageNum = req.get("pageNum") == null ? 1 : ((Number) req.get("pageNum")).longValue();
        long pageSize = req.get("pageSize") == null ? 20 : ((Number) req.get("pageSize")).longValue();
        if (pageNum < 1) pageNum = 1;
        if (pageSize < 1 || pageSize > 200) pageSize = 20;

        QueryWrapper<XianyuClaudeSession> qw = new QueryWrapper<>();
        if (req.get("accountId") != null) qw.eq("xianyu_account_id", req.get("accountId"));
        if (req.get("xyGoodsId") != null && !req.get("xyGoodsId").toString().isBlank())
            qw.eq("xy_goods_id", req.get("xyGoodsId").toString());
        if (req.get("buyerUserId") != null && !req.get("buyerUserId").toString().isBlank())
            qw.eq("buyer_user_id", req.get("buyerUserId").toString());
        qw.orderByDesc("last_active_at");

        Page<XianyuClaudeSession> page = new Page<>(pageNum, pageSize);
        Page<XianyuClaudeSession> res = sessionMapper.selectPage(page, qw);
        return ResultObject.success(Map.of(
                "total", res.getTotal(),
                "list", res.getRecords()
        ));
    }

    /**
     * 查某会话的全部消息
     */
    @PostMapping("/messages")
    public ResultObject<List<XianyuClaudeSessionMessage>> messages(@RequestBody Map<String, Object> req) {
        Long sessionId = req.get("sessionId") == null ? null : ((Number) req.get("sessionId")).longValue();
        if (sessionId == null) return ResultObject.failed("sessionId 必填");
        // 上限 500 条，避免一次拉爆
        List<XianyuClaudeSessionMessage> list = messageMapper.selectBySessionId(sessionId, 500);
        return ResultObject.success(list);
    }
}