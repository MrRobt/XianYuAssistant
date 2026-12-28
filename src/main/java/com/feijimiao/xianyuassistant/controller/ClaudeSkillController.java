package com.feijimiao.xianyuassistant.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.feijimiao.xianyuassistant.common.ResultObject;
import com.feijimiao.xianyuassistant.config.claude.DynamicClaudeChatClientManager;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSkill;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSkillMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Claude 技能管理 Controller
 * 提供技能目录的 CRUD + Claude 渠道状态查询
 */
@Slf4j
@RestController
@RequestMapping("/api/claude-skill")
public class ClaudeSkillController {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Autowired
    private XianyuClaudeSkillMapper skillMapper;

    @Autowired
    private DynamicClaudeChatClientManager chatClientManager;

    /** 列出全部技能（含 disabled） */
    @PostMapping("/list")
    public ResultObject<List<XianyuClaudeSkill>> list() {
        List<XianyuClaudeSkill> list = skillMapper.selectList(null);
        return ResultObject.success(list);
    }

    /** 列出已启用的技能 */
    @PostMapping("/listEnabled")
    public ResultObject<List<XianyuClaudeSkill>> listEnabled() {
        List<XianyuClaudeSkill> list = skillMapper.selectAllEnabled();
        return ResultObject.success(list);
    }

    /** 按 ID 查询 */
    @PostMapping("/get")
    public ResultObject<XianyuClaudeSkill> get(@RequestBody Map<String, Object> req) {
        Long id = req.get("id") == null ? null : ((Number) req.get("id")).longValue();
        if (id == null) return ResultObject.failed("id 不能为空");
        XianyuClaudeSkill skill = skillMapper.selectById(id);
        return ResultObject.success(skill);
    }

    /** 按 code 查询 */
    @PostMapping("/getByCode")
    public ResultObject<XianyuClaudeSkill> getByCode(@RequestBody Map<String, Object> req) {
        String code = (String) req.get("skillCode");
        if (code == null || code.isBlank()) return ResultObject.failed("skillCode 不能为空");
        XianyuClaudeSkill skill = skillMapper.selectByCode(code);
        return ResultObject.success(skill);
    }

    /** 新增 */
    @PostMapping("/create")
    public ResultObject<XianyuClaudeSkill> create(@RequestBody XianyuClaudeSkill skill) {
        if (skill.getSkillCode() == null || skill.getSkillCode().isBlank()) {
            return ResultObject.failed("skillCode 不能为空");
        }
        XianyuClaudeSkill existing = skillMapper.selectByCode(skill.getSkillCode());
        if (existing != null) {
            return ResultObject.failed("skillCode 已存在: " + skill.getSkillCode());
        }
        String now = LocalDateTime.now().format(FORMATTER);
        skill.setId(null);
        skill.setCreateTime(now);
        skill.setUpdateTime(now);
        if (skill.getIsBuiltin() == null) skill.setIsBuiltin(0);
        if (skill.getEnabled() == null) skill.setEnabled(1);
        if (skill.getMaxToolCalls() == null) skill.setMaxToolCalls(10);
        if (skill.getMaxSessionMessages() == null) skill.setMaxSessionMessages(40);
        skillMapper.insert(skill);
        log.info("[ClaudeSkill] 创建技能: skillCode={}", skill.getSkillCode());
        return ResultObject.success(skill);
    }

    /** 更新（按 id） */
    @PostMapping("/update")
    public ResultObject<?> update(@RequestBody XianyuClaudeSkill skill) {
        if (skill.getId() == null) return ResultObject.failed("id 不能为空");
        skill.setUpdateTime(LocalDateTime.now().format(FORMATTER));
        skill.setCreateTime(null);
        skillMapper.updateById(skill);
        log.info("[ClaudeSkill] 更新技能: id={}, skillCode={}", skill.getId(), skill.getSkillCode());
        return ResultObject.success(null);
    }

    /** 启用/禁用 */
    @PostMapping("/toggle")
    public ResultObject<?> toggle(@RequestBody Map<String, Object> req) {
        Long id = req.get("id") == null ? null : ((Number) req.get("id")).longValue();
        Integer enabled = req.get("enabled") == null ? null : ((Number) req.get("enabled")).intValue();
        if (id == null || enabled == null) return ResultObject.failed("id 和 enabled 必填");
        LambdaUpdateWrapper<XianyuClaudeSkill> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(XianyuClaudeSkill::getId, id)
                .set(XianyuClaudeSkill::getEnabled, enabled)
                .set(XianyuClaudeSkill::getUpdateTime, LocalDateTime.now().format(FORMATTER));
        skillMapper.update(null, wrapper);
        log.info("[ClaudeSkill] 切换状态: id={}, enabled={}", id, enabled);
        return ResultObject.success(null);
    }

    /** 删除（非内置） */
    @PostMapping("/delete")
    public ResultObject<?> delete(@RequestBody Map<String, Object> req) {
        Long id = req.get("id") == null ? null : ((Number) req.get("id")).longValue();
        if (id == null) return ResultObject.failed("id 不能为空");
        XianyuClaudeSkill skill = skillMapper.selectById(id);
        if (skill == null) return ResultObject.failed("技能不存在");
        if (skill.getIsBuiltin() != null && skill.getIsBuiltin() == 1) {
            return ResultObject.failed("内置技能不可删除");
        }
        skillMapper.deleteById(id);
        log.info("[ClaudeSkill] 删除技能: id={}, skillCode={}", id, skill.getSkillCode());
        return ResultObject.success(null);
    }

    /** Claude 渠道状态 */
    @PostMapping("/status")
    public ResultObject<DynamicClaudeChatClientManager.ClaudeStatusInfo> status() {
        return ResultObject.success(chatClientManager.getStatusInfo());
    }
}