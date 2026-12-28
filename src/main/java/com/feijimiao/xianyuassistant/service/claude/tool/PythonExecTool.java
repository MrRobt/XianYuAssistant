package com.feijimiao.xianyuassistant.service.claude.tool;

import com.feijimiao.xianyuassistant.entity.bo.ClaudeToolCallResult;
import com.feijimiao.xianyuassistant.entity.bo.ToolExecutionContext;
import com.feijimiao.xianyuassistant.service.claude.ToolExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
public class PythonExecTool implements ToolExecutor {

    /** AST 静态扫描：检测危险关键词 */
    private static final List<String> DANGEROUS_PATTERNS = List.of(
        "import os", "import sys", "import subprocess", "import socket",
        "import urllib", "import http", "from os", "from sys", "from subprocess",
        "from socket", "from http", "from urllib",
        "__import__", "eval(", "exec(", "compile(", "open(", ".open(",
        "subprocess.", "socket.", "os.system", "os.popen",
        "pty.", "tty.", "fcntl.", "resource.",
        "pickle.", "marshall.", "shelve.",
        "requests.", "urllib2.", "httpx.", "aiohttp.",
        "eval ", "eval(", "exec ", "exec("
    );

    /** 白名单模块 */
    private static final Set<String> ALLOWED_MODULES = Set.of(
        "math", "json", "re", "statistics", "datetime", "collections",
        "itertools", "functools", "random", "hashlib", "base64",
        "urllib.parse", "urllib.error", "urllib.request",
        "textwrap", "decimal", "fractions", "copy", "pprint",
        "bisect", "heapq", "queue", "weakref", "types", "operator",
        "io", "warnings", "enum", "pathlib"
    );

    private final ExecutorService executor = Executors.newCachedThreadPool();

    @Override
    public String name() { return "python_exec"; }

    @Override
    public ClaudeToolCallResult execute(Map<String, Object> args, ToolExecutionContext ctx) {
        String code = args.containsKey("code") ? String.valueOf(args.get("code")) : null;
        if (code == null || code.isBlank()) {
            return result(false, null, "参数 code 不能为空");
        }

        // 1. AST 静态扫描
        String scanResult = scanForDanger(code);
        if (scanResult != null) {
            return result(false, null, scanResult);
        }

        // 2. 写入临时文件
        Path scriptFile;
        try {
            Path sandboxDir = Paths.get(ctx.getSandboxCwd());
            Files.createDirectories(sandboxDir);
            String uuid = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            scriptFile = sandboxDir.resolve("exec_" + uuid + ".py");
            Files.writeString(scriptFile, code, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return result(false, null, "无法创建脚本文件: " + e.getMessage());
        }

        try {
            // 3. 构建 ProcessBuilder（清空环境变量，仅保留最小必要变量）
            ProcessBuilder pb = new ProcessBuilder();
            pb.command("python3", "-I", "-S", scriptFile.toString());

            Map<String, String> env = new HashMap<>();
            env.put("PATH", System.getenv("PATH") != null ? System.getenv("PATH") : "/usr/bin:/bin");
            env.put("PYTHONIOENCODING", "utf-8");
            env.put("PYTHONDONTWRITEBYTECODE", "1");
            env.put("HOME", ctx.getSandboxCwd());
            pb.environment().clear();
            pb.environment().putAll(env);

            pb.redirectErrorStream(false);
            Process process = pb.start();

            // 4. 异步收集输出（带字节数截断）
            StringBuilder stdout = new StringBuilder();
            StringBuilder stderr = new StringBuilder();
            AtomicBoolean truncated = new AtomicBoolean(false);
            int maxBytes = ctx.getMaxOutputBytes();

            ExecutorService processExecutor = Executors.newSingleThreadExecutor();
            Future<Integer> processFuture = processExecutor.submit(() -> {
                int result;
                try {
                    result = process.waitFor();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result = -1;
                }
                return result;
            });

            Future<?> stdoutFuture = executor.submit(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    char[] buf = new char[1024];
                    int len;
                    while ((len = reader.read(buf)) != -1) {
                        synchronized (stdout) {
                            if (stdout.length() + len > maxBytes) {
                                int remaining = maxBytes - stdout.length();
                                if (remaining > 0) {
                                    stdout.append(buf, 0, remaining);
                                }
                                truncated.set(true);
                                process.destroyForcibly();
                                return;
                            }
                            stdout.append(buf, 0, len);
                        }
                    }
                } catch (Exception ignored) {}
            });

            Future<?> stderrFuture = executor.submit(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                    char[] buf = new char[1024];
                    int len;
                    while ((len = reader.read(buf)) != -1) {
                        synchronized (stderr) {
                            if (stderr.length() + len > maxBytes) {
                                int remaining = maxBytes - stderr.length();
                                if (remaining > 0) {
                                    stderr.append(buf, 0, remaining);
                                }
                                return;
                            }
                            stderr.append(buf, 0, len);
                        }
                    }
                } catch (Exception ignored) {}
            });

            // 5. 等待进程结束（带超时）
            int exitCode;
            try {
                exitCode = processFuture.get(ctx.getTimeoutMs(), TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                processFuture.cancel(true);
                process.destroyForcibly();
                exitCode = -1;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
                exitCode = -1;
            } finally {
                processExecutor.shutdown();
            }

            // 等待 stdout/stderr 收集完成
            long waitMs = Math.min(ctx.getTimeoutMs() + 1000L, 5000L);
            try {
                stdoutFuture.get(waitMs, TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {}
            try {
                stderrFuture.get(waitMs, TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {}

            String out = stdout.toString();
            String err = stderr.toString();
            if (truncated.get()) {
                err = (err.isEmpty() ? "" : err + "\n") + "[输出被截断，超出 " + maxBytes + " 字节限制]";
            }

            // 清理临时文件
            Files.deleteIfExists(scriptFile);

            return result(true, "{\"stdout\": " + escapeJson(out) + ", \"stderr\": " + escapeJson(err) + ", \"exit_code\": " + exitCode + "}",
                    "执行完成，退出码=" + exitCode + (truncated.get() ? "（输出已截断）" : ""));

        } catch (Exception e) {
            log.error("[PythonExecTool] 执行异常", e);
            try { Files.deleteIfExists(scriptFile); } catch (IOException ignored) {}
            return result(false, null, "执行异常: " + e.getMessage());
        }
    }

    /** AST 静态扫描 */
    private String scanForDanger(String code) {
        String lower = code.toLowerCase();
        for (String pattern : DANGEROUS_PATTERNS) {
            if (lower.contains(pattern.toLowerCase())) {
                return "禁止使用危险模式: " + pattern + "（如需文件/网络操作请上传文件或使用图片生成等专用工具）";
            }
        }
        // 检查 from X import（允许列表外模块）
        Pattern fromPat = Pattern.compile(
            "from\\s+([a-zA-Z_][a-zA-Z0-9_.]*)\\s+import",
            Pattern.CASE_INSENSITIVE);
        Matcher m = fromPat.matcher(code);
        while (m.find()) {
            String module = m.group(1);
            if (!ALLOWED_MODULES.contains(module) && !module.startsWith(".")) {
                return "禁止导入未允许的模块: " + module + "。允许的模块：" + ALLOWED_MODULES;
            }
        }
        // 检查 import X（裸导入）
        Pattern impPat = Pattern.compile(
            "^\\s*import\\s+([a-zA-Z_][a-zA-Z0-9_.]*)",
            Pattern.MULTILINE | Pattern.CASE_INSENSITIVE);
        m = impPat.matcher(code);
        while (m.find()) {
            String module = m.group(1).split("\\.")[0];
            if (!ALLOWED_MODULES.contains(module) && !module.equals("this")) {
                return "禁止导入未允许的模块: " + module + "。允许的模块：" + ALLOWED_MODULES;
            }
        }
        return null;
    }

    private ClaudeToolCallResult result(boolean ok, String data, String summary) {
        return ClaudeToolCallResult.builder()
                .ok(ok).data(data)
                .summary(summary)
                .error(ok ? null : summary)
                .build();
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
