package com.feijimiao.xianyuassistant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import org.apache.ibatis.type.JdbcType;

@Data
@TableName("xianyu_claude_skill")
public class XianyuClaudeSkill {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String skillCode;
    private String skillName;
    private Integer skillType;      // 1=TOOL_CALL, 2=CLAUDE_CODE, 3=PLAIN_TEXT
    private String description;
    private String systemPrompt;
    private String toolDefinitions; // JSON
    private String toolConfig;      // JSON
    private String defaultModel;
    private Integer maxToolCalls;
    private Integer maxSessionMessages;
    @TableField(jdbcType = JdbcType.TINYINT)
    private Integer enabled;
    @TableField(jdbcType = JdbcType.TINYINT)
    private Integer isBuiltin;
    private Integer sortOrder;
    private String createTime;
    private String updateTime;
}
