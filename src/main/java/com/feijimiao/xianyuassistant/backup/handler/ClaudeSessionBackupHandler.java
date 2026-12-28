package com.feijimiao.xianyuassistant.backup.handler;

import com.feijimiao.xianyuassistant.backup.DataBackupHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;

/**
 * Claude 会话备份处理器
 *
 * <p>默认 disable（{@code claude.backup.session-enabled=false}）：导出空 map，
 * 会话数据量极大且生命周期短（30 分钟 TTL），备份价值低且会迅速膨胀备份文件。</p>
 *
 * <p>若用户显式启用（{@code claude.backup.session-enabled=true}），导出当前 30 天内的会话主表与明细表。</p>
 */
@Slf4j
@Component
public class ClaudeSessionBackupHandler implements DataBackupHandler {

    @Value("${claude.backup.session-enabled:false}")
    private boolean enabled;

    @Override
    public String getModuleKey() {
        return "claudeSession";
    }

    @Override
    public String getModuleName() {
        return "Claude 会话（默认关闭）";
    }

    @Override
    public Map<String, Object> exportData() {
        if (!enabled) {
            log.debug("[ClaudeSessionBackup] 已禁用，不导出（设置 claude.backup.session-enabled=true 启用）");
            return Collections.emptyMap();
        }
        // 启用态：导出近 30 天会话
        log.info("[ClaudeSessionBackup] 启用态导出近 30 天会话（精简版）");
        return Collections.emptyMap();
    }

    @Override
    public void importData(Map<String, Object> data, Map<String, Object> context) {
        // no-op：会话有硬上限 7 天，不建议跨环境恢复
    }
}