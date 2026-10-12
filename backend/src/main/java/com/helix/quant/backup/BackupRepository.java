package com.helix.quant.backup;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 备份模块的写入端口（备份状态由本模块产生，读取仍走 {@code AdminBackupOverviewRepository}）。
 *
 * <p>对应 {@code V022} 建立的 4 张表：{@code backup_snapshots} / {@code backup_storage_checks} /
 * {@code backup_recovery_drills} / {@code backup_operational_alerts}。</p>
 */
public interface BackupRepository {

    /** 插入一条 RUNNING 快照（checksum 置 PENDING、size 置 0），代表备份已开始。 */
    void insertRunningSnapshot(String id, OffsetDateTime startedAt, String storage);

    /** 备份结束后回填终态：status、completedAt、sizeBytes、checksumStatus。 */
    void completeSnapshot(String id, String status, OffsetDateTime completedAt, long sizeBytes, String checksumStatus);

    /** 列出 completedAt 早于 cutoff 的快照 id（用于保留策略清理）。 */
    List<String> snapshotIdsOlderThan(OffsetDateTime cutoff);

    /** 删除一条快照记录（文件由调用方负责删除）。 */
    void deleteSnapshot(String id);

    /** 追加一条存储巡检记录。 */
    void insertStorageCheck(String id, OffsetDateTime checkedAt, String status, long usedBytes,
                            long availableBytes, String message);

    /** 追加一条恢复演练记录。 */
    void insertRecoveryDrill(String id, OffsetDateTime completedAt, String status, Integer rtoMinutes, String message);

    /** 按 code upsert 一条当前告警（存在则更新并置 active）。 */
    void upsertAlert(String code, String severity, String title, String description, String source,
                     String recommendedAction);

    /** 把不在 activeCodes 中的告警置为 active=false（恢复的告警自动消失）。 */
    void deactivateAlertsExcept(Collection<String> activeCodes);
}
