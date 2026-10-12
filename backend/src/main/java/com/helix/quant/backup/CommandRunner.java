package com.helix.quant.backup;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 外部命令执行端口。
 *
 * <p>把 pg_dump / pg_restore / psql 的调用抽象成接口，便于单测打桩（无需真的装 PostgreSQL 客户端）。</p>
 */
public interface CommandRunner {

    /** 执行命令并返回退出码与输出；超时或无法启动时抛 {@link CommandExecutionException}。 */
    Result run(List<String> command, Map<String, String> environment, Duration timeout);

    /** 命令执行结果。 */
    record Result(int exitCode, String stdout, String stderr) {
        public boolean succeeded() {
            return exitCode == 0;
        }
    }
}
