package com.feijimiao.xianyuassistant.controller;

import com.feijimiao.xianyuassistant.common.ResultObject;
import com.feijimiao.xianyuassistant.service.SysSettingService;
import com.feijimiao.xianyuassistant.service.bo.SaveSettingReqBO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Claude 售后默认 system prompt 配置
 *
 * <p>写入 sys_setting.claude_default_system_prompt，运行时由 ClaudeSkillExecutor 读取；
 * 为空时回退到内置默认（"你是一个专业的闲鱼卖家助手..."）。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/claude-system-prompt")
public class ClaudeSystemPromptController {

    private static final String SETTING_KEY = "claude_default_system_prompt";
    private static final String SETTING_DESC = "Claude 售后默认 system prompt（CLI 模式下无 skill 时使用）";

    @Autowired
    private SysSettingService sysSettingService;

    @PostMapping("/get")
    public ResultObject<Map<String, String>> get() {
        String v = sysSettingService.getSettingValue(SETTING_KEY);
        return ResultObject.success(Map.of("settingKey", SETTING_KEY, "settingValue", v == null ? "" : v));
    }

    @PostMapping("/save")
    public ResultObject<?> save(@RequestBody Map<String, Object> req) {
        String prompt = req.get("prompt") == null ? "" : req.get("prompt").toString();
        SaveSettingReqBO bo = new SaveSettingReqBO();
        bo.setSettingKey(SETTING_KEY);
        bo.setSettingValue(prompt);
        bo.setSettingDesc(SETTING_DESC);
        sysSettingService.saveSetting(bo);
        log.info("[ClaudePrompt] 更新默认 system prompt：长度={}", prompt.length());
        return ResultObject.success(null);
    }
}