package com.feijimiao.xianyuassistant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import org.apache.ibatis.type.JdbcType;

@Data
@TableName("xianyu_goods_skill_binding")
public class XianyuGoodsSkillBinding {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long xianyuAccountId;
    private Long xianyuGoodsId;
    private String xyGoodsId;
    private Long skillId;
    @TableField(jdbcType = JdbcType.TINYINT)
    private Integer priority;
    @TableField(jdbcType = JdbcType.TINYINT)
    private Integer enabled;
    private String extraConfig; // JSON
    private String createTime;
    private String updateTime;
}
