package com.helix.quant.admin;

import java.time.LocalDate;
import java.util.Map;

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
        String storageMode) {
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
                latestCompleteTradingDate, commonBacktestEnd, pointInTime, null);
    }

    public DatasetAdminRequest(String id, String version, String manifestHash, String adjustmentMode,
                               LocalDate coverageStart, LocalDate coverageEnd, String qualityStatus,
                               String sourceProvider, String licenseType, String market, String frequency,
                               String timeZone, String serviceStatus, String generatedAt, String qualityReportRef,
                               Boolean pointInTimeSupport) {
        this(id, version, manifestHash, adjustmentMode, coverageStart, coverageEnd, qualityStatus,
                sourceProvider, licenseType, market, frequency, timeZone, serviceStatus, generatedAt,
                qualityReportRef, pointInTimeSupport, null, null, null, null, null, null, null);
    }
}
