package com.feijimiao.xianyuassistant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSkill;
import org.apache.ibatis.annotations.*;

@Mapper
public interface XianyuClaudeSkillMapper extends BaseMapper<XianyuClaudeSkill> {

    @Select("SELECT * FROM xianyu_claude_skill WHERE enabled = 1 ORDER BY sort_order ASC")
    java.util.List<XianyuClaudeSkill> selectAllEnabled();

    @Select("SELECT * FROM xianyu_claude_skill WHERE skill_code = #{skillCode}")
    XianyuClaudeSkill selectByCode(@Param("skillCode") String skillCode);
}
