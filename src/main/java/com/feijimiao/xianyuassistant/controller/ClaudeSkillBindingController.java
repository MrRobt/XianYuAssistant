package com.feijimiao.xianyuassistant.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.feijimiao.xianyuassistant.common.ResultObject;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSkill;
import com.feijimiao.xianyuassistant.entity.XianyuGoodsSkillBinding;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSkillMapper;
import com.feijimiao.xianyuassistant.mapper.XianyuGoodsSkillBindingMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Claude 技能绑定 Controller
 * 商品 ↔ Claude 技能多对多绑定管理
 */
@Slf4j
@RestController
@RequestMapping("/api/claude-skill-binding")
public class ClaudeSkillBindingController {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Autowired
    private XianyuGoodsSkillBindingMapper bindingMapper;

    @Autowired
    private XianyuClaudeSkillMapper skillMapper;

    /** 列出商品的全部绑定（含禁用） */
    @PostMapping("/list")
    public ResultObject<List<XianyuGoodsSkillBinding>> list(@RequestBody Map<String, Object> req) {
        Long accountId = req.get("accountId") == null ? null : ((Number) req.get("accountId")).longValue();
        String xyGoodsId = (String) req.get("xyGoodsId");
        if (accountId == null || xyGoodsId == null || xyGoodsId.isBlank()) {
            return ResultObject.failed("accountId 和 xyGoodsId 必填");
        }
        LambdaQueryWrapper<XianyuGoodsSkillBinding> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(XianyuGoodsSkillBinding::getXianyuAccountId, accountId)
                .eq(XianyuGoodsSkillBinding::getXyGoodsId, xyGoodsId)
                .orderByAsc(XianyuGoodsSkillBinding::getPriority);
        List<XianyuGoodsSkillBinding> list = bindingMapper.selectList(wrapper);
        return ResultObject.success(list);
    }

    /** 列出商品的绑定（合并 skill 信息，方便前端展示） */
    @PostMapping("/listWithSkill")
    public ResultObject<List<Map<String, Object>>> listWithSkill(@RequestBody Map<String, Object> req) {
        Long accountId = req.get("accountId") == null ? null : ((Number) req.get("accountId")).longValue();
        String xyGoodsId = (String) req.get("xyGoodsId");
        if (accountId == null || xyGoodsId == null || xyGoodsId.isBlank()) {
            return ResultObject.failed("accountId 和 xyGoodsId 必填");
        }
        List<XianyuGoodsSkillBinding> bindings = bindingMapper.selectList(
                new LambdaQueryWrapper<XianyuGoodsSkillBinding>()
                        .eq(XianyuGoodsSkillBinding::getXianyuAccountId, accountId)
                        .eq(XianyuGoodsSkillBinding::getXyGoodsId, xyGoodsId)
                        .orderByAsc(XianyuGoodsSkillBinding::getPriority));
        List<Map<String, Object>> result = new ArrayList<>();
        for (XianyuGoodsSkillBinding b : bindings) {
            Map<String, Object> map = new HashMap<>();
            map.put("id", b.getId());
            map.put("skillId", b.getSkillId());
            map.put("priority", b.getPriority());
            map.put("enabled", b.getEnabled());
            map.put("extraConfig", b.getExtraConfig());
            map.put("createTime", b.getCreateTime());
            XianyuClaudeSkill skill = skillMapper.selectById(b.getSkillId());
            map.put("skill", skill);
            result.add(map);
        }
        return ResultObject.success(result);
    }

    /** 覆盖式绑定：先删后插（便于前端一次性提交多技能） */
    @PostMapping("/bind")
    public ResultObject<?> bind(@RequestBody Map<String, Object> req) {
        Long accountId = req.get("accountId") == null ? null : ((Number) req.get("accountId")).longValue();
        String xyGoodsId = (String) req.get("xyGoodsId");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) req.get("items");
        if (accountId == null || xyGoodsId == null || xyGoodsId.isBlank()) {
            return ResultObject.failed("accountId 和 xyGoodsId 必填");
        }
        if (items == null) items = new ArrayList<>();

        // 删除旧的
        bindingMapper.deleteByAccountAndGoodsId(accountId, xyGoodsId);

        String now = LocalDateTime.now().format(FORMATTER);
        for (Map<String, Object> it : items) {
            Long skillId = it.get("skillId") == null ? null : ((Number) it.get("skillId")).longValue();
            if (skillId == null) continue;
            XianyuGoodsSkillBinding b = new XianyuGoodsSkillBinding();
            b.setXianyuAccountId(accountId);
            b.setXyGoodsId(xyGoodsId);
            b.setSkillId(skillId);
            b.setPriority(it.get("priority") == null ? 100 : ((Number) it.get("priority")).intValue());
            b.setEnabled(it.get("enabled") == null ? 1 : ((Number) it.get("enabled")).intValue());
            b.setExtraConfig((String) it.get("extraConfig"));
            b.setCreateTime(now);
            bindingMapper.insert(b);
        }
        log.info("[ClaudeSkillBinding] 绑定覆盖完成: accountId={}, xyGoodsId={}, count={}", accountId, xyGoodsId, items.size());
        return ResultObject.success(null);
    }

    /** 切换启用 */
    @PostMapping("/toggle")
    public ResultObject<?> toggle(@RequestBody Map<String, Object> req) {
        Long id = req.get("id") == null ? null : ((Number) req.get("id")).longValue();
        Integer enabled = req.get("enabled") == null ? null : ((Number) req.get("enabled")).intValue();
        if (id == null || enabled == null) return ResultObject.failed("id 和 enabled 必填");
        XianyuGoodsSkillBinding b = bindingMapper.selectById(id);
        if (b == null) return ResultObject.failed("绑定不存在");
        b.setEnabled(enabled);
        bindingMapper.updateById(b);
        return ResultObject.success(null);
    }

    /** 删除单条绑定 */
    @PostMapping("/delete")
    public ResultObject<?> delete(@RequestBody Map<String, Object> req) {
        Long id = req.get("id") == null ? null : ((Number) req.get("id")).longValue();
        if (id == null) return ResultObject.failed("id 必填");
        bindingMapper.deleteById(id);
        return ResultObject.success(null);
    }
}