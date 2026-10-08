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

/**
 * 基于 QWeSDK Python 子进程的策略编译器实现。
 *
 * <p>通过 {@code python -m m.worker.compile_strategy} 启动子进程，把源码以 JSON 从标准输入喂入，
 * 读取标准输出解析为 {@link StrategyCompileResult}。编译受 {@code timeout} 限制，超时会强制结束进程。</p>
 *
 * <p>生命周期：无状态、线程安全，可作为单例 Bean 长期复用。</p>
 */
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
        // 以编译脚本是否存在作为 QWeSDK 目录有效的判据。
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
                // 超时后强制结束子进程，避免残留进程。
                process.destroyForcibly();
                return failed("COMPILE_TIMEOUT", "策略编译超时");
            }
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.exitValue() != 0 && stdout.isBlank()) {
                // 非零退出且无输出，说明编译器本身异常（而非返回了结构化错误）。
                return failed("COMPILER_FAILED", "策略编译器异常退出");
            }
            return objectMapper.readValue(stdout, StrategyCompileResult.class);
        } catch (Exception exception) {
            return failed("COMPILER_FAILED", "策略编译器无法启动");
        }
    }

    /**
     * 从子进程环境中剔除所有名称含 {@code CLICKHOUSE} 的环境变量。
     *
     * <p>策略源码由用户提供，编译期不应让它接触到行情库凭据，
     * 避免源码在编译阶段读取或泄露 ClickHouse 连接信息。</p>
     */
    static void scrubClickHouseEnvironment(Map<String, String> environment) {
        environment.keySet().removeIf(key -> key != null && key.toUpperCase(Locale.ROOT).contains("CLICKHOUSE"));
    }

    /**
     * 解析 QWeSDK 根目录，优先级：显式配置 &gt; 环境变量 {@code QWESDK_ROOT} &gt; 从工作目录向上探测。
     *
     * <p>探测时以 {@code m/worker/compile_strategy.py} 是否存在作为有效标志；
     * 全部候选都不命中时回退到 {@code ../../QWeSDK}（后续 {@link #available()} 会判定为不可用）。</p>
     */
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
