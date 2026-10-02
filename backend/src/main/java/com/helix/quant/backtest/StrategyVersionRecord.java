package com.helix.quant.backtest;

import java.util.Map;

public record StrategyVersionRecord(
        String id,
        String strategyId,
        String ownerId,
        int versionNo,
        String codeHash,
        String status,
        Map<String, Object> parameterSchema,
        String templateVersionId,
        String code,
        String strategyName) {
    public StrategyVersionRecord(String id, String strategyId, String ownerId, int versionNo,
                                 String codeHash, String status, Map<String, Object> parameterSchema,
                                 String templateVersionId, String code) {
        this(id, strategyId, ownerId, versionNo, codeHash, status, parameterSchema,
                templateVersionId, code, null);
    }

    public StrategyVersionRecord(String id, String strategyId, int versionNo, String codeHash,
                                 String status, Map<String, Object> parameterSchema) {
        this(id, strategyId, null, versionNo, codeHash, status, parameterSchema, null, null, null);
    }

    public StrategyVersionRecord(String id, String strategyId, int versionNo, String codeHash,
                                 String status, Map<String, Object> parameterSchema,
                                 String templateVersionId) {
        this(id, strategyId, null, versionNo, codeHash, status, parameterSchema, templateVersionId, null, null);
    }

    public StrategyVersionRecord(String id, String strategyId, int versionNo, String codeHash,
                                 String status, Map<String, Object> parameterSchema,
                                 String templateVersionId, String code) {
        this(id, strategyId, null, versionNo, codeHash, status, parameterSchema, templateVersionId, code, null);
    }
}
