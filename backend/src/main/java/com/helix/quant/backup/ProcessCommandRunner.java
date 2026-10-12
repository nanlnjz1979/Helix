package com.helix.quant.backup;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 基于 {@link ProcessBuilder} 的命令执行器。
 *
 * <p>关键点：stdout/stderr 必须**并发**读取，否则子进程缓冲区写满会死锁；用 {@code waitFor(timeout)} 强制超时，
 * 超时后 {@code destroyForcibly} 收尸。环境变量按需注入（备份用 {@code PGPASSWORD}）。</p>
 */
public final class ProcessCommandRunner implements CommandRunner {

    @Override
    public Result run(List<String> command, Map<String, String> environment, Duration timeout) {
        if (command == null || command.isEmpty()) {
            throw new CommandExecutionException("命令为空");
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().putAll(environment);
        try {
            Process process = builder.start();
            Collector stdout = Collector.start(process.getInputStream());
            Collector stderr = Collector.start(process.getErrorStream());
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new CommandExecutionException("命令超时：" + String.join(" ", command));
            }
            return new Result(process.exitValue(), stdout.await(), stderr.await());
        } catch (IOException exception) {
            throw new CommandExecutionException("命令无法启动：" + command.get(0), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new CommandExecutionException("命令被中断", exception);
        }
    }

    /** 后台线程把输入流读进内存缓冲区，主线程可在进程结束后安全取用。 */
    private static final class Collector {
        private final Thread thread;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        private Collector(InputStream input) {
            this.thread = new Thread(() -> {
                try (input) {
                    input.transferTo(buffer);
                } catch (IOException ignored) {
                    // 进程被强制结束时的读中断属正常情况
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        static Collector start(InputStream input) {
            return new Collector(input);
        }

        String await() {
            try {
                thread.join();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            return buffer.toString(StandardCharsets.UTF_8);
        }
    }
}
