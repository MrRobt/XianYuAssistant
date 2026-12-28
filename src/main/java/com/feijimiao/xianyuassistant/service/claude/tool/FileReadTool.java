package com.feijimiao.xianyuassistant.service.claude.tool;

import com.feijimiao.xianyuassistant.entity.bo.ClaudeToolCallResult;
import com.feijimiao.xianyuassistant.entity.bo.ToolExecutionContext;
import com.feijimiao.xianyuassistant.service.claude.ToolExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

@Slf4j
@Component
public class FileReadTool implements ToolExecutor {

    @Override
    public String name() { return "file_read"; }

    @Override
    public ClaudeToolCallResult execute(Map<String, Object> args, ToolExecutionContext ctx) {
        try {
            String pathStr = args.containsKey("path") ? String.valueOf(args.get("path")) : null;
            Integer maxBytes = args.containsKey("max_bytes") ? ((Number) args.get("max_bytes")).intValue() : 4096;

            if (pathStr == null || pathStr.isBlank()) {
                return ClaudeToolCallResult.builder()
                        .ok(false).error("参数 path 不能为空").build();
            }

            // 安全校验：禁止绝对路径和路径穿越
            if (pathStr.contains("..") || pathStr.startsWith("/") || pathStr.matches("^[A-Za-z]:.*")) {
                return ClaudeToolCallResult.builder()
                        .ok(false).error("禁止访问沙箱目录外的文件").build();
            }

            Path sandboxRoot = Paths.get(ctx.getSandboxCwd()).toAbsolutePath().normalize();
            Path targetFile = sandboxRoot.resolve(pathStr).normalize();

            // 确保解析后的路径在 sandboxRoot 内
            if (!targetFile.startsWith(sandboxRoot)) {
                return ClaudeToolCallResult.builder()
                        .ok(false).error("禁止访问沙箱目录外的文件").build();
            }

            if (!Files.exists(targetFile)) {
                return ClaudeToolCallResult.builder()
                        .ok(false).error("文件不存在: " + pathStr).build();
            }

            long fileSize = Files.size(targetFile);
            if (fileSize > maxBytes) {
                return ClaudeToolCallResult.builder()
                        .ok(false).error("文件超过最大字节数限制（" + maxBytes + "字节）").build();
            }

            String content = Files.readString(targetFile);
            if (content.length() > maxBytes) {
                content = content.substring(0, maxBytes);
            }

            return ClaudeToolCallResult.builder()
                    .ok(true)
                    .data("{\"content\": " + escapeJson(content) + ", \"bytes\": " + fileSize + "}")
                    .summary("读取成功，共 " + content.length() + " 字符")
                    .build();

        } catch (IOException e) {
            log.warn("[FileReadTool] 读取失败: {}", e.getMessage());
            return ClaudeToolCallResult.builder()
                    .ok(false).error("读取文件失败: " + e.getMessage()).build();
        } catch (Exception e) {
            log.error("[FileReadTool] 执行异常", e);
            return ClaudeToolCallResult.builder()
                    .ok(false).error("执行异常: " + e.getMessage()).build();
        }
    }

    private String escapeJson(String s) {
        if (s == null) return "\"\"";
        return "\"" + s.replace("\\", "\\\\")
                        .replace("\"", "\\\"")
                        .replace("\n", "\\n")
                        .replace("\r", "\\r")
                        .replace("\t", "\\t") + "\"";
    }
}
