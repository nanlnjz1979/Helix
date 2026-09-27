package com.helix.quant.strategy;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class PythonStrategyCompiler implements StrategyCompiler {
    private final String python;
    private final Path root;
    private final ObjectMapper objectMapper;
    private final Duration timeout;

    public PythonStrategyCompiler(String python, Path root, ObjectMapper objectMapper, Duration timeout) {
        this.python = python == null || python.isBlank() ? "python3" : python;
        this.root = root;
        this.objectMapper = objectMapper;
        this.timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
    }

    @Override
    public boolean available() {
        return root != null && Files.isRegularFile(root.resolve("m/worker/compile_strategy.py"));
    }

    @Override
    public StrategyCompileResult compile(String code, String entryPoint) {
        if (!available()) {
            return failed("COMPILER_UNAVAILABLE", "未找到 QWeSDK 编译器");
        }
        ProcessBuilder builder = new ProcessBuilder(python, "-m", "m.worker.compile_strategy");
        builder.directory(root.toFile());
        Map<String, String> environment = builder.environment();
        environment.put("PYTHONPATH", root.toString());
        scrubClickHouseEnvironment(environment);
        try {
            Process process = builder.start();
            try (OutputStream stdin = process.getOutputStream()) {
                stdin.write(objectMapper.writeValueAsBytes(Map.of(
                        "code", code == null ? "" : code,
                        "entryPoint", entryPoint == null ? "qwesdk_callback_v1" : entryPoint)));
            }
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                return failed("COMPILE_TIMEOUT", "策略编译超时");
            }
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.exitValue() != 0 && stdout.isBlank()) {
                return failed("COMPILER_FAILED", "策略编译器异常退出");
            }
            return objectMapper.readValue(stdout, StrategyCompileResult.class);
        } catch (Exception exception) {
            return failed("COMPILER_FAILED", "策略编译器无法启动");
        }
    }

    static void scrubClickHouseEnvironment(Map<String, String> environment) {
        environment.keySet().removeIf(key -> key != null && key.toUpperCase(Locale.ROOT).contains("CLICKHOUSE"));
    }

    static Path resolveRoot(String configured) {
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured);
        }
        String env = System.getenv("QWESDK_ROOT");
        if (env != null && !env.isBlank()) {
            return Path.of(env);
        }
        Path dir = Path.of(System.getProperty("user.dir", ".")).toAbsolutePath();
        Path[] candidates = {
                dir.resolve("../../QWeSDK"),
                dir.resolve("../QWeSDK"),
                dir.resolve("QWeSDK")
        };
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate.resolve("m/worker/compile_strategy.py"))) {
                return candidate.normalize();
            }
        }
        return dir.resolve("../../QWeSDK").normalize();
    }

    private static StrategyCompileResult failed(String code, String message) {
        return new StrategyCompileResult("error", null, null, List.of(),
                List.of(new StrategyCompileDiagnostic(code, message, null)), message);
    }
}
