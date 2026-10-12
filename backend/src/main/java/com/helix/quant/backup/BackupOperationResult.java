package com.helix.quant.backup;

import java.time.OffsetDateTime;

/**
 * 一次手动备份操作的结果。
 *
 * @param action   动作标识：{@code BACKUP} / {@code STORAGE_CHECK} / {@code RECOVERY_DRILL}
 * @param status   结果：{@code SUCCEEDED} / {@code FAILED}
 * @param backupId 备份动作产生的快照 ID，其余动作恒为 {@code null}
 * @param message  面向运维的结果说明（失败时含外部命令的退出码与 stderr 摘要）
 * @param at       完成时刻
 */
public record BackupOperationResult(String action, String status, String backupId, String message, OffsetDateTime at) {
}
