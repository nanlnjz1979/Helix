package com.helix.quant.backup;

/** 外部命令无法执行（启动失败、超时、被中断）时抛出。 */
public class CommandExecutionException extends RuntimeException {
    public CommandExecutionException(String message) {
        super(message);
    }

    public CommandExecutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
