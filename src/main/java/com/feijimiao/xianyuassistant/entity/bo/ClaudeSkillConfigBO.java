package com.feijimiao.xianyuassistant.entity.bo;

import com.feijimiao.xianyuassistant.entity.XianyuClaudeSkill;
import com.feijimiao.xianyuassistant.entity.XianyuGoodsSkillBinding;
import lombok.Data;

@Data
public class ClaudeSkillConfigBO {
    private XianyuClaudeSkill skill;
    private XianyuGoodsSkillBinding binding;
    private String effectiveSystemPrompt;  // binding.extra_config 覆盖后的值
    private String effectiveToolConfig;     // binding.extra_config 覆盖后的值
    private Integer effectiveMaxToolCalls;
    private Integer effectiveMaxSessionMessages;
    private String effectiveModel;
}
