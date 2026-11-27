package com.helix.quant.backtest;

import java.util.Map;

/**
 * 策略版本记录（目录侧投影）。
 *
 * <p>ownerId 为策略归属人（用于草稿可见性判断）；codeHash 为源码摘要（须与 code 一致）；
 * status 取值 draft/published/archived 等；parameterSchema 用于校验回测参数；
 * strategyDeleted 标识所属策略是否已软删。保留多个构造器以兼容不同调用方。
 */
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
        String strategyName,
        boolean strategyDeleted,
        Map<String, Object> executionCapabilities) {
    public StrategyVersionRecord(String id, String strategyId, String ownerId, int versionNo,
                                 String codeHash, String status, Map<String, Object> parameterSchema,
                                 String templateVersionId, String code, String strategyName) {
        this(id, strategyId, ownerId, versionNo, codeHash, status, parameterSchema,
                templateVersionId, code, strategyName, false, null);
    }

    public StrategyVersionRecord(String id, String strategyId, String ownerId, int versionNo,
                                 String codeHash, String status, Map<String, Object> parameterSchema,
                                 String templateVersionId, String code, String strategyName,
                                 boolean strategyDeleted) {
        this(id, strategyId, ownerId, versionNo, codeHash, status, parameterSchema,
                templateVersionId, code, strategyName, strategyDeleted, null);
    }

    public StrategyVersionRecord(String id, String strategyId, String ownerId, int versionNo,
                                 String codeHash, String status, Map<String, Object> parameterSchema,
                                 String templateVersionId, String code) {
        this(id, strategyId, ownerId, versionNo, codeHash, status, parameterSchema,
                templateVersionId, code, null, false, null);
    }

    public StrategyVersionRecord(String id, String strategyId, int versionNo, String codeHash,
                                 String status, Map<String, Object> parameterSchema) {
        this(id, strategyId, null, versionNo, codeHash, status, parameterSchema,
                null, null, null, false, null);
    }

    public StrategyVersionRecord(String id, String strategyId, int versionNo, String codeHash,
                                 String status, Map<String, Object> parameterSchema,
                                 String templateVersionId) {
        this(id, strategyId, null, versionNo, codeHash, status, parameterSchema,
                templateVersionId, null, null, false, null);
    }

    public StrategyVersionRecord(String id, String strategyId, int versionNo, String codeHash,
                                 String status, Map<String, Object> parameterSchema,
                                 String templateVersionId, String code) {
        this(id, strategyId, null, versionNo, codeHash, status, parameterSchema,
                templateVersionId, code, null, false, null);
    }
}
