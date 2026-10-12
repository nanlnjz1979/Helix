package com.helix.quant.backup;

/**
 * 备份配置不完整，无法执行备份操作。
 *
 * <p>继承 {@link IllegalStateException}：调度器在 {@code helix.backup.enabled=true} 时靠这个异常在
 * 启动期 fail-fast，改成别的类型会悄悄改变那段语义。</p>
 */
public class BackupNotConfiguredException extends IllegalStateException {
    public BackupNotConfiguredException(String message) {
        super(message);
    }
}
