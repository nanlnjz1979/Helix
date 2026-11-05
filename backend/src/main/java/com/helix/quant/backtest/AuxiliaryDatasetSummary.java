package com.helix.quant.backtest;

import java.util.Map;

/** Frozen, execution-safe metadata for a non-primary dataset role. */
public record AuxiliaryDatasetSummary(
        String role,
        String id,
        String version,
        String manifestHash,
        String projectionHash,
        Map<String, String> coverage,
        String qualityStatus,
        boolean pointInTime,
        Map<String, String> executionMappings,
        String storageMode,
        Map<String, String> sourceCutoffs) {

    public AuxiliaryDatasetSummary(
            String role,
            String id,
            String version,
            String manifestHash,
            String projectionHash,
            Map<String, String> coverage,
            String qualityStatus,
            boolean pointInTime,
            Map<String, String> executionMappings) {
        this(role, id, version, manifestHash, projectionHash, coverage, qualityStatus,
                pointInTime, executionMappings, null, null);
    }
}
