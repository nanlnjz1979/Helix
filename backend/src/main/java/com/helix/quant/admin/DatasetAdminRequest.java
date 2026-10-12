package com.helix.quant.admin;

import java.time.LocalDate;
import java.util.Map;

/**
 * 数据集登记请求体。
 *
 * <p>{@code manifestHash} 必须与 {@code manifestJson} 按 {@link ManifestHashing} 规则重算的结果一致；
 * {@code storageMode} 缺省视为 {@code immutable_table}。保留历史重载构造以兼容旧调用点。
 */
public record DatasetAdminRequest(
        String id,
        String version,
        String manifestHash,
        String adjustmentMode,
        LocalDate coverageStart,
        LocalDate coverageEnd,
        String qualityStatus,
        String sourceProvider,
        String licenseType,
        String market,
        String frequency,
        String timeZone,
        String serviceStatus,
        String generatedAt,
        String qualityReportRef,
        Boolean pointInTimeSupport,
        String schemaVersion,
        Map<String, Object> manifestJson,
        Map<String, Object> componentCoverage,
        LocalDate latestCompleteTradingDate,
        LocalDate commonBacktestEnd,
        Map<String, Object> pointInTime,
        String storageMode,
        String displayName) {
    /** 兼容重载：旧调用点（带 storageMode、不含 displayName）保持可用。 */
    public DatasetAdminRequest(String id, String version, String manifestHash, String adjustmentMode,
                               LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                               String sourceProvider, String licenseType, String market, String frequency,
                               String timeZone, String serviceStatus, String generatedAt, String qualityReportRef,
                               Boolean pointInTimeSupport, String schemaVersion, Map<String, Object> manifestJson,
                               Map<String, Object> componentCoverage, LocalDate latestCompleteTradingDate,
                               LocalDate commonBacktestEnd, Map<String, Object> pointInTime, String storageMode) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus,
                sourceProvider, licenseType, market, frequency, timeZone, serviceStatus, generatedAt,
                qualityReportRef, pointInTimeSupport, schemaVersion, manifestJson, componentCoverage,
                latestCompleteTradingDate, commonBacktestEnd, pointInTime, storageMode, null);
    }

    public DatasetAdminRequest(String id, String version, String manifestHash, String adjustmentMode,
                               LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                               String sourceProvider, String licenseType, String market, String frequency,
                               String timeZone, String serviceStatus, String generatedAt, String qualityReportRef,
                               Boolean pointInTimeSupport, String schemaVersion, Map<String, Object> manifestJson,
                               Map<String, Object> componentCoverage, LocalDate latestCompleteTradingDate,
                               LocalDate commonBacktestEnd, Map<String, Object> pointInTime) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus,
                sourceProvider, licenseType, market, frequency, timeZone, serviceStatus, generatedAt,
                qualityReportRef, pointInTimeSupport, schemaVersion, manifestJson, componentCoverage,
                latestCompleteTradingDate, commonBacktestEnd, pointInTime, null, null);
    }

    public DatasetAdminRequest(String id, String version, String manifestHash, String adjustmentMode,
                               LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                               String sourceProvider, String licenseType, String market, String frequency,
                               String timeZone, String serviceStatus, String generatedAt, String qualityReportRef,
                               Boolean pointInTimeSupport) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus,
                sourceProvider, licenseType, market, frequency, timeZone, serviceStatus, generatedAt,
                qualityReportRef, pointInTimeSupport, null, null, null, null, null, null, null, null);
    }
}
