package com.feijimiao.xianyuassistant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSessionMessage;
import org.apache.ibatis.annotations.*;

@Mapper
public interface XianyuClaudeSessionMessageMapper extends BaseMapper<XianyuClaudeSessionMessage> {

    @Select("SELECT * FROM xianyu_claude_session_message " +
            "WHERE session_id = #{sessionId} ORDER BY id ASC LIMIT #{limit}")
    java.util.List<XianyuClaudeSessionMessage> selectBySessionId(
            @Param("sessionId") Long sessionId,
            @Param("limit") int limit);

    @Delete("DELETE FROM xianyu_claude_session_message " +
            "WHERE session_id = #{sessionId} AND id <= (SELECT id FROM xianyu_claude_session_message WHERE session_id = #{sessionId} ORDER BY id DESC LIMIT 1 OFFSET #{keepCount})")
    int deleteOlderThan(@Param("sessionId") Long sessionId, @Param("keepCount") int keepCount);
}
