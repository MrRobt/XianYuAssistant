package com.feijimiao.xianyuassistant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import org.apache.ibatis.type.JdbcType;

@Data
@TableName("xianyu_claude_cli_session")
public class XianyuClaudeCliSession {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long xianyuAccountId;
    private String xyGoodsId;
    private String buyerUserId;
    private String claudeSessionId;
    private String workingDir;
    private String lastActiveAt;
    private Integer messageCount;
    @TableField(jdbcType = JdbcType.TINYINT)
    private Integer state;
    private String createdAt;
}
