package com.feijimiao.xianyuassistant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.feijimiao.xianyuassistant.entity.XianyuClaudeSession;
import org.apache.ibatis.annotations.*;

@Mapper
public interface XianyuClaudeSessionMapper extends BaseMapper<XianyuClaudeSession> {

    @Select("SELECT * FROM xianyu_claude_session WHERE session_key = #{sessionKey}")
    XianyuClaudeSession selectByKey(@Param("sessionKey") String sessionKey);

    @Update("UPDATE xianyu_claude_session SET message_count = message_count + 1, " +
            "last_active_at = datetime('now', 'localtime') WHERE id = #{id}")
    int touch(@Param("id") Long id);

    @Delete("DELETE FROM xianyu_claude_session WHERE last_active_at < datetime('now', '-' || #{minutes} || ' minutes')")
    int deleteExpired(@Param("minutes") int minutes);
}
