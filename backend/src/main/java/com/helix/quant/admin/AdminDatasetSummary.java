package com.helix.quant.admin;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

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
        String storageMode) {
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
                componentCoverage, latestCompleteTradingDate, commonBacktestEnd, pointInTime, null);
    }

    public AdminDatasetSummary(String id, String version, String manifestHash, String adjustmentMode,
                               LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                               String lifecycleStatus, String sourceProvider, String licenseType, String market,
                               String frequency, String timeZone, String serviceStatus, OffsetDateTime generatedAt,
                               String qualityReportRef, boolean pointInTimeSupport, OffsetDateTime registeredAt,
                               OffsetDateTime updatedAt) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus, lifecycleStatus,
                sourceProvider, licenseType, market, frequency, timeZone, serviceStatus, generatedAt,
                qualityReportRef, pointInTimeSupport, registeredAt, updatedAt, null, null, null, null, null, null, null);
    }
}
