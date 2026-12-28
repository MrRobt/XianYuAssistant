package com.feijimiao.xianyuassistant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.feijimiao.xianyuassistant.entity.XianyuGoodsSkillBinding;
import org.apache.ibatis.annotations.*;

@Mapper
public interface XianyuGoodsSkillBindingMapper extends BaseMapper<XianyuGoodsSkillBinding> {

    @Select("SELECT b.* FROM xianyu_goods_skill_binding b " +
            "INNER JOIN xianyu_claude_skill s ON b.skill_id = s.id " +
            "WHERE b.xianyu_account_id = #{accountId} AND b.xy_goods_id = #{xyGoodsId} " +
            "AND b.enabled = 1 AND s.enabled = 1 " +
            "ORDER BY b.priority ASC")
    java.util.List<XianyuGoodsSkillBinding> selectEnabledByAccountAndGoodsId(
            @Param("accountId") Long accountId,
            @Param("xyGoodsId") String xyGoodsId);

    @Delete("DELETE FROM xianyu_goods_skill_binding " +
            "WHERE xianyu_account_id = #{accountId} AND xy_goods_id = #{xyGoodsId}")
    int deleteByAccountAndGoodsId(
            @Param("accountId") Long accountId,
            @Param("xyGoodsId") String xyGoodsId);
}
