package com.feijimiao.xianyuassistant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeCliSession;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface XianyuClaudeCliSessionMapper extends BaseMapper<XianyuClaudeCliSession> {

    @Select("SELECT * FROM xianyu_claude_cli_session " +
            "WHERE xianyu_account_id = #{accountId} AND xy_goods_id = #{xyGoodsId} " +
            "AND buyer_user_id = #{buyerUserId} AND state = 1 " +
            "ORDER BY id DESC LIMIT 1")
    XianyuClaudeCliSession selectActive(@Param("accountId") Long accountId,
                                         @Param("xyGoodsId") String xyGoodsId,
                                         @Param("buyerUserId") String buyerUserId);

    @Update("UPDATE xianyu_claude_cli_session " +
            "SET claude_session_id = #{claudeSessionId}, " +
            "working_dir = #{workingDir}, " +
            "last_active_at = #{lastActiveAt}, " +
            "message_count = message_count + 1 " +
            "WHERE id = #{id}")
    int touch(@Param("id") Long id,
              @Param("claudeSessionId") String claudeSessionId,
              @Param("workingDir") String workingDir,
              @Param("lastActiveAt") String lastActiveAt);
}
