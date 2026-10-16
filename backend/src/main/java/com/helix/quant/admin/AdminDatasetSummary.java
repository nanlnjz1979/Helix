package com.helix.quant.admin;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 数据集版本的对外摘要（登记/查询/迁移的返回体）。
 *
 * <p>其中 {@code lifecycleStatus} 为生命周期状态（registered/ready/blocked/withdrawn），
 * {@code qualityStatus} 为质量状态（ready/warning/blocked）；{@code manifestJson} 等 JSON 字段为原始元数据。
 * 保留两个历史重载构造以兼容不含 storageMode/JSON 的旧调用点，缺省字段以 null 填充。
 * {@code versionCount} 为同一数据集 id 的版本总数，仅在列表查询中填充。
 */
public record AdminDatasetSummary(
        String id,
        String version,
        String manifestHash,
        String adjustmentMode,
        LocalDate coverageStart,
        LocalDate coverageEnd,
        String qualityStatus,
        String lifecycleStatus,
        String sourceProvider,
        String licenseType,
        String market,
        String frequency,
        String timeZone,
        String serviceStatus,
        OffsetDateTime generatedAt,
        String qualityReportRef,
        boolean pointInTimeSupport,
        OffsetDateTime registeredAt,
        OffsetDateTime updatedAt,
        String schemaVersion,
        Map<String, Object> manifestJson,
        Map<String, Object> componentCoverage,
        LocalDate latestCompleteTradingDate,
        LocalDate commonBacktestEnd,
        Map<String, Object> pointInTime,
        String storageMode,
        Integer versionCount,
        String displayName) {
    public AdminDatasetSummary(String id, String version, String manifestHash, String adjustmentMode,
                               LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                               String lifecycleStatus, String sourceProvider, String licenseType, String market,
                               String frequency, String timeZone, String serviceStatus, OffsetDateTime generatedAt,
                               String qualityReportRef, boolean pointInTimeSupport, OffsetDateTime registeredAt,
                               OffsetDateTime updatedAt, String schemaVersion, Map<String, Object> manifestJson,
                               Map<String, Object> componentCoverage, LocalDate latestCompleteTradingDate,
                               LocalDate commonBacktestEnd, Map<String, Object> pointInTime) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus, lifecycleStatus,
                sourceProvider, licenseType, market, frequency, timeZone, serviceStatus, generatedAt,
                qualityReportRef, pointInTimeSupport, registeredAt, updatedAt, schemaVersion, manifestJson,
                componentCoverage, latestCompleteTradingDate, commonBacktestEnd, pointInTime, null, null, null);
    }

    public AdminDatasetSummary(String id, String version, String manifestHash, String adjustmentMode,
                               LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                               String lifecycleStatus, String sourceProvider, String licenseType, String market,
                               String frequency, String timeZone, String serviceStatus, OffsetDateTime generatedAt,
                               String qualityReportRef, boolean pointInTimeSupport, OffsetDateTime registeredAt,
                               OffsetDateTime updatedAt) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus, lifecycleStatus,
                sourceProvider, licenseType, market, frequency, timeZone, serviceStatus, generatedAt,
                qualityReportRef, pointInTimeSupport, registeredAt, updatedAt, null, null, null, null, null, null, null, null, null);
    }
}
