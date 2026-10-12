package com.helix.quant.backup;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 备份与恢复配置（前缀 {@code helix.backup}）。
 *
 * <p>{@code enabled} 为总开关，默认 false——高风险操作不默认开启；{@code dir} 备份落盘目录（单机场景即本机某目录）；
 * {@code pgDump}/{@code pgRestore}/{@code psql} 为 PostgreSQL 客户端命令路径；{@code commandTimeout} 单条外部命令超时；
 * {@code storageMinFreeBytes} 备份盘最小可用空间阈值（低于即告警）；{@code drillStaleDays} 多久没做恢复演练算过期；
 * {@code postBackupCommand} 备份成功后的可选外传命令（如 rsync），留空跳过。</p>
 */
@ConfigurationProperties(prefix = "helix.backup")
public record BackupProperties(
        boolean enabled,
        String dir,
        String pgDump,
        String pgRestore,
        String psql,
        Duration commandTimeout,
        long storageMinFreeBytes,
        int drillStaleDays,
        String postBackupCommand
) {
    /** 启用状态下校验必填项；配置不完整时抛 {@link BackupNotConfiguredException}，避免带病启动。 */
    public void requireComplete() {
        if (!enabled) return;
        requireOperable();
        if (drillStaleDays <= 0) {
            throw new BackupNotConfiguredException("helix.backup 配置不完整");
        }
    }

    /**
     * 校验执行一次备份操作所需的配置。
     *
     * <p>与 {@link #requireComplete()} 的区别是**不看 {@code enabled}**：手动触发在自动定时备份关闭时
     * 也必须可用，但同样需要完整的目录与命令配置，否则会执行到一半才失败。</p>
     */
    public void requireOperable() {
        if (dir == null || dir.isBlank() || pgDump == null || pgDump.isBlank() || pgRestore == null
                || pgRestore.isBlank() || psql == null || psql.isBlank() || commandTimeout == null
                || commandTimeout.isZero() || commandTimeout.isNegative() || storageMinFreeBytes <= 0) {
            throw new BackupNotConfiguredException("helix.backup 配置不完整");
        }
    }
}
