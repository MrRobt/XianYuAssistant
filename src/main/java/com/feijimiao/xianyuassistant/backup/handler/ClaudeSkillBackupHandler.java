package com.feijimiao.xianyuassistant.backup.handler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.feijimiao.xianyuassistant.backup.DataBackupHandler;
import com.feijimiao.xianyuassistant.entity.XianyuAccount;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSkill;
import com.feijimiao.xianyuassistant.entity.XianyuGoodsSkillBinding;
import com.feijimiao.xianyuassistant.mapper.XianyuAccountMapper;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSkillMapper;
import com.feijimiao.xianyuassistant.mapper.XianyuGoodsSkillBindingMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Claude 技能 + 商品绑定 备份处理器
 * 备份 xianyu_claude_skill 和 xianyu_goods_skill_binding 两张表
 */
@Slf4j
@Component
public class ClaudeSkillBackupHandler implements DataBackupHandler {

    @Autowired
    private XianyuClaudeSkillMapper skillMapper;

    @Autowired
    private XianyuGoodsSkillBindingMapper bindingMapper;

    @Autowired
    private XianyuAccountMapper accountMapper;

    @Override
    public String getModuleKey() {
        return "claudeSkill";
    }

    @Override
    public String getModuleName() {
        return "Claude 技能与绑定";
    }

    @Override
    public Map<String, Object> exportData() {
        Map<String, Object> data = new LinkedHashMap<>();

        // 技能目录（仅导出非内置）
        List<XianyuClaudeSkill> skills = skillMapper.selectList(
                new LambdaQueryWrapper<XianyuClaudeSkill>().ne(XianyuClaudeSkill::getIsBuiltin, 1));
        List<Map<String, Object>> skillList = new ArrayList<>();
        for (XianyuClaudeSkill s : skills) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("skillCode", s.getSkillCode());
            m.put("skillName", s.getSkillName());
            m.put("skillType", s.getSkillType());
            m.put("description", s.getDescription());
            m.put("systemPrompt", s.getSystemPrompt());
            m.put("toolDefinitions", s.getToolDefinitions());
            m.put("toolConfig", s.getToolConfig());
            m.put("defaultModel", s.getDefaultModel());
            m.put("maxToolCalls", s.getMaxToolCalls());
            m.put("maxSessionMessages", s.getMaxSessionMessages());
            m.put("enabled", s.getEnabled());
            m.put("sortOrder", s.getSortOrder());
            skillList.add(m);
        }
        data.put("skills", skillList);

        // 商品绑定（按 UNB 索引，方便跨账号恢复）
        List<XianyuGoodsSkillBinding> bindings = bindingMapper.selectList(null);
        List<Map<String, Object>> bindingList = new ArrayList<>();
        for (XianyuGoodsSkillBinding b : bindings) {
            XianyuAccount account = accountMapper.selectById(b.getXianyuAccountId());
            if (account == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("unb", account.getUnb());
            m.put("xyGoodsId", b.getXyGoodsId());
            m.put("skillCode", findSkillCode(b.getSkillId()));
            m.put("priority", b.getPriority());
            m.put("enabled", b.getEnabled());
            m.put("extraConfig", b.getExtraConfig());
            bindingList.add(m);
        }
        data.put("bindings", bindingList);

        return data;
    }

    @Override
    public void importData(Map<String, Object> data, Map<String, Object> context) {
        if (data == null) return;

        @SuppressWarnings("unchecked")
        Map<String, Long> unbToAccountId = context.get("unbToAccountId") != null
                ? (Map<String, Long>) context.get("unbToAccountId") : Collections.emptyMap();

        // 1. 恢复非内置技能
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> skillMaps = (List<Map<String, Object>>) data.get("skills");
        if (skillMaps != null) {
            for (Map<String, Object> m : skillMaps) {
                String skillCode = (String) m.get("skillCode");
                if (skillCode == null) continue;
                XianyuClaudeSkill existing = skillMapper.selectByCode(skillCode);
                XianyuClaudeSkill s = new XianyuClaudeSkill();
                s.setSkillCode(skillCode);
                s.setSkillName((String) m.get("skillName"));
                s.setSkillType(m.get("skillType") == null ? null : ((Number) m.get("skillType")).intValue());
                s.setDescription((String) m.get("description"));
                s.setSystemPrompt((String) m.get("systemPrompt"));
                s.setToolDefinitions((String) m.get("toolDefinitions"));
                s.setToolConfig((String) m.get("toolConfig"));
                s.setDefaultModel((String) m.get("defaultModel"));
                s.setMaxToolCalls(m.get("maxToolCalls") == null ? null : ((Number) m.get("maxToolCalls")).intValue());
                s.setMaxSessionMessages(m.get("maxSessionMessages") == null ? null : ((Number) m.get("maxSessionMessages")).intValue());
                s.setEnabled(m.get("enabled") == null ? Integer.valueOf(1) : Integer.valueOf(((Number) m.get("enabled")).intValue()));
                s.setSortOrder(m.get("sortOrder") == null ? null : ((Number) m.get("sortOrder")).intValue());
                s.setIsBuiltin(0);

                if (existing == null) {
                    skillMapper.insert(s);
                } else {
                    s.setId(existing.getId());
                    skillMapper.updateById(s);
                }
            }
        }

        // 2. 恢复商品绑定
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> bindingMaps = (List<Map<String, Object>>) data.get("bindings");
        if (bindingMaps != null) {
            for (Map<String, Object> m : bindingMaps) {
                String unb = (String) m.get("unb");
                String xyGoodsId = (String) m.get("xyGoodsId");
                String skillCode = (String) m.get("skillCode");
                if (unb == null || xyGoodsId == null || skillCode == null) continue;
                Long accountId = unbToAccountId.get(unb);
                if (accountId == null) continue;
                XianyuClaudeSkill skill = skillMapper.selectByCode(skillCode);
                if (skill == null) continue;

                LambdaQueryWrapper<XianyuGoodsSkillBinding> wrapper = new LambdaQueryWrapper<>();
                wrapper.eq(XianyuGoodsSkillBinding::getXianyuAccountId, accountId)
                        .eq(XianyuGoodsSkillBinding::getXyGoodsId, xyGoodsId)
                        .eq(XianyuGoodsSkillBinding::getSkillId, skill.getId());
                XianyuGoodsSkillBinding existing = bindingMapper.selectOne(wrapper);

                XianyuGoodsSkillBinding b = new XianyuGoodsSkillBinding();
                b.setXianyuAccountId(accountId);
                b.setXyGoodsId(xyGoodsId);
                b.setSkillId(skill.getId());
                b.setPriority(m.get("priority") == null ? 100 : ((Number) m.get("priority")).intValue());
                b.setEnabled(m.get("enabled") == null ? 1 : ((Number) m.get("enabled")).intValue());
                b.setExtraConfig((String) m.get("extraConfig"));
                if (existing == null) {
                    bindingMapper.insert(b);
                } else {
                    b.setId(existing.getId());
                    bindingMapper.updateById(b);
                }
            }
        }
    }

    private String findSkillCode(Long skillId) {
        if (skillId == null) return null;
        XianyuClaudeSkill skill = skillMapper.selectById(skillId);
        return skill != null ? skill.getSkillCode() : null;
    }
}