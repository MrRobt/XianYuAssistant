package com.feijimiao.xianyuassistant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("xianyu_claude_session")
public class XianyuClaudeSession {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String sessionKey;
    private Long xianyuAccountId;
    private String xyGoodsId;
    private String buyerUserId;
    private Long skillId;
    private String skillCode;
    private Integer messageCount;
    private Integer tokenEstimate;
    private String compressedAt;
    private String lastActiveAt;
    private String createdAt;
}
