package com.feijimiao.xianyuassistant.controller;

import com.feijimiao.xianyuassistant.common.ResultObject;
import com.feijimiao.xianyuassistant.service.claude.ClaudeCliService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Claude API 连通性测试 Controller
 *
 * <p>无需登录闲鱼账号、无需真实消息流量，直接复用 ClaudeCliService 配置发最小请求
 * ({@code messages=[{role:user, content:"ping"}]}, max_tokens=16) 验证：
 * <ul>
 *   <li>anthropic_base_url 是否可达</li>
 *   <li>anthropic_api_key 是否有效（401/403 即 key 错）</li>
 *   <li>anthropic_model 是否能被该代理路由</li>
 *   <li>协议头（Anthropic vs OpenAI 兼容）配置是否正确</li>
 * </ul>
 *
 * <p>本接口只读配置 + 一次小请求，不写 xianyu_claude_session 表。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/claude-api")
public class ClaudeApiTestController {

    @Autowired
    private ClaudeCliService claudeCliService;

    @PostMapping("/test")
    public ResultObject<ClaudeCliService.TestResult> test(@RequestBody(required = false) Map<String, Object> body) {
        try {
            ClaudeCliService.TestResult r = claudeCliService.testConnection();
            if (r.ok) {
                log.info("[ClaudeApiTest] ok model={} latencyMs={} snippet={}", r.model, r.latencyMs, r.replySnippet);
                return ResultObject.success(r);
            } else {
                log.warn("[ClaudeApiTest] failed httpStatus={} error={}", r.httpStatus, r.error);
                return ResultObject.success(r); // 同样返回 200，让前端根据 data.ok 判定
            }
        } catch (Exception e) {
            log.error("[ClaudeApiTest] 异常", e);
            ClaudeCliService.TestResult r = new ClaudeCliService.TestResult();
            r.error = "测试异常: " + e.getClass().getSimpleName() + ": " + e.getMessage();
            return ResultObject.success(r);
        }
    }
}