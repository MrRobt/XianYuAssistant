package com.feijimiao.xianyuassistant.service.claude;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSkill;
import com.feijimiao.xianyuassistant.entity.XianyuGoodsSkillBinding;
import com.feijimiao.xianyuassistant.entity.bo.ClaudeSkillConfigBO;
import com.feijimiao.xianyuassistant.mapper.XianyuClaudeSkillMapper;
import com.feijimiao.xianyuassistant.mapper.XianyuGoodsSkillBindingMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Claude 技能路由
 * 决定当前买家+商品应使用哪个 Claude 技能
 */
@Slf4j
@Component
public class ClaudeSkillRouter {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private XianyuGoodsSkillBindingMapper bindingMapper;

    @Autowired
    private XianyuClaudeSkillMapper skillMapper;

    /**
     * 路由决策：返回该买家+商品应使用的技能配置（按 priority 取第一个可用）
     *
     * @return Optional.empty() 表示无 Claude 技能可绑定
     */
    public Optional<ClaudeSkillConfigBO> route(Long accountId, String xyGoodsId) {
        if (accountId == null || xyGoodsId == null || xyGoodsId.isBlank()) {
            return Optional.empty();
        }

        List<XianyuGoodsSkillBinding> bindings = bindingMapper.selectEnabledByAccountAndGoodsId(accountId, xyGoodsId);
        if (bindings == null || bindings.isEmpty()) {
            log.debug("[ClaudeRouter] 商品未绑定任何 Claude 技能: accountId={}, xyGoodsId={}", accountId, xyGoodsId);
            return Optional.empty();
        }

        for (XianyuGoodsSkillBinding binding : bindings) {
            XianyuClaudeSkill skill = skillMapper.selectById(binding.getSkillId());
            if (skill == null) continue;

            ClaudeSkillConfigBO config = mergeConfig(skill, binding);
            log.info("[ClaudeRouter] 选中技能: accountId={}, xyGoodsId={}, skillCode={}, priority={}",
                    accountId, xyGoodsId, skill.getSkillCode(), binding.getPriority());
            return Optional.of(config);
        }

        return Optional.empty();
    }

    private ClaudeSkillConfigBO mergeConfig(XianyuClaudeSkill skill, XianyuGoodsSkillBinding binding) {
        ClaudeSkillConfigBO cfg = new ClaudeSkillConfigBO();
        cfg.setSkill(skill);
        cfg.setBinding(binding);

        // 默认值：来自 skill
        String systemPrompt = skill.getSystemPrompt();
        String toolConfig = skill.getToolConfig();
        Integer maxToolCalls = skill.getMaxToolCalls();
        Integer maxSessionMessages = skill.getMaxSessionMessages();
        String model = skill.getDefaultModel();

        // 覆盖值：来自 binding.extra_config（如果存在）
        if (binding.getExtraConfig() != null && !binding.getExtraConfig().isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(binding.getExtraConfig());
                if (node.hasNonNull("system_prompt")) {
                    systemPrompt = node.get("system_prompt").asText(systemPrompt);
                }
                if (node.hasNonNull("tool_config")) {
                    toolConfig = node.get("tool_config").toString();
                }
                if (node.hasNonNull("max_tool_calls")) {
                    maxToolCalls = node.get("max_tool_calls").asInt(maxToolCalls == null ? 10 : maxToolCalls);
                }
                if (node.hasNonNull("max_session_messages")) {
                    maxSessionMessages = node.get("max_session_messages").asInt(maxSessionMessages == null ? 40 : maxSessionMessages);
                }
                if (node.hasNonNull("model")) {
                    model = node.get("model").asText(model);
                }
            } catch (Exception e) {
                log.warn("[ClaudeRouter] 解析 binding.extra_config 失败: {}", e.getMessage());
            }
        }

        cfg.setEffectiveSystemPrompt(systemPrompt);
        cfg.setEffectiveToolConfig(toolConfig);
        cfg.setEffectiveMaxToolCalls(maxToolCalls != null ? maxToolCalls : 10);
        cfg.setEffectiveMaxSessionMessages(maxSessionMessages != null ? maxSessionMessages : 40);
        cfg.setEffectiveModel(model);
        return cfg;
    }
}