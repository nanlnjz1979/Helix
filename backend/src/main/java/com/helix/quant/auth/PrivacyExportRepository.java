package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 隐私导出持久化端口。
 * consumeForDownload 须以「下载即消费」语义原子执行：仅当导出属于该用户、未过期且未被消费过时才返回记录，
 * 否则返回空，避免同一导出被重复下载或跨用户下载。
 */
public interface PrivacyExportRepository {
    /** 保存一条导出记录（含生成时的数据快照）。 */
    PrivacyExport save(PrivacyExport export);
    /** 原子消费一条导出用于下载；now 用于判定过期，返回空表示不可下载。 */
    Optional<PrivacyExport> consumeForDownload(String userId, String exportId, OffsetDateTime now);
}
