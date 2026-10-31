package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.helix.quant.entitlement.PointsLedgerRepository;
import com.helix.quant.entitlement.BacktestQuotaService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 回测结果受理服务：校验并幂等落库执行侧回传的 {@link BacktestResult}，并推进运行终态。
 *
 * <p>一次受理的关键步骤（同一事务内）：格式/任务关联/R8 核心指标校验 → payload 摘要校验 →
 * artifact 元数据校验 → insertIfAbsent 幂等落库 → 落交易/持仓明细 → 推进状态（succeeded/failed/timed_out）
 * → 结算或退还积分 → 释放配额 → 记录资源用量。
 * 仅当运行处于非终态（见 {@link #canRecordTerminalResult}）时才推进状态；重复回传返回 alreadyPersisted=true。
 * 多个构造器用于兼容不同装配程度（测试/精简部署可传 null 依赖，对应能力自动跳过）。
 */
@Service
public class BacktestResultService {
    private final BacktestResultRepository results;
    private final BacktestRunRepository runs;
    private final ObjectMapper objectMapper;
    private final PointsLedgerRepository pointsLedger;
    private final BacktestQuotaService quotaService;
    private final BacktestResourceUsageRepository resourceUsage;
    private final BacktestTradeRepository tradeDetails;
    private final BacktestPositionRepository positionDetails;
    private final BacktestArtifactRepository artifactRepository;

    /** 一次带归属校验的结果查询：运行快照始终存在，结果可能尚未落库。 */
    public record ResultLookup(BacktestRunSnapshot run, Optional<BacktestResult> result) {
        public ResultLookup {
            result = result == null ? Optional.empty() : result;
        }
    }

    public BacktestResultService(BacktestResultRepository results, BacktestRunRepository runs, ObjectMapper objectMapper) {
        this(results, runs, objectMapper, null, null, null, null, null, null);
    }

    public BacktestResultService(BacktestResultRepository results, BacktestRunRepository runs,
                                 ObjectMapper objectMapper, PointsLedgerRepository pointsLedger) {
        this(results, runs, objectMapper, pointsLedger, null, null, null, null, null);
    }

    public BacktestResultService(BacktestResultRepository results, BacktestRunRepository runs,
                                 ObjectMapper objectMapper, PointsLedgerRepository pointsLedger,
                                 BacktestQuotaService quotaService, BacktestResourceUsageRepository resourceUsage) {
        this(results, runs, objectMapper, pointsLedger, quotaService, resourceUsage, null, null, null);
    }

    @Autowired
    public BacktestResultService(BacktestResultRepository results, BacktestRunRepository runs,
                                 ObjectMapper objectMapper, PointsLedgerRepository pointsLedger,
                                 BacktestQuotaService quotaService, BacktestResourceUsageRepository resourceUsage,
                                 BacktestTradeRepository tradeDetails, BacktestPositionRepository positionDetails,
                                 BacktestArtifactRepository artifactRepository) {
        this.results = results;
        this.runs = runs;
        this.objectMapper = objectMapper;
        this.pointsLedger = pointsLedger;
        this.quotaService = quotaService;
        this.resourceUsage = resourceUsage;
        this.tradeDetails = tradeDetails;
        this.positionDetails = positionDetails;
        this.artifactRepository = artifactRepository;
    }

    public BacktestResultService(BacktestResultRepository results, BacktestRunRepository runs,
                                 ObjectMapper objectMapper, PointsLedgerRepository pointsLedger,
                                 BacktestQuotaService quotaService, BacktestResourceUsageRepository resourceUsage,
                                 BacktestTradeRepository tradeDetails, BacktestPositionRepository positionDetails) {
        this(results, runs, objectMapper, pointsLedger, quotaService, resourceUsage,
                tradeDetails, positionDetails, null);
    }

    /**
     * 受理一次结果回传。
     *
     * @param runId  回测运行 ID，须与结果一致且运行存在
     * @param result 执行侧结果
     * @return {@link BacktestResultAcceptance}，alreadyPersisted=true 表示命中已有结果（未重复落库/结算）
     * @throws BacktestNotFoundException   运行不存在
     * @throws BacktestValidationException 格式、任务关联、checksum、核心指标或 artifact 校验失败
     * @implNote 副作用：写 backtest_results/artifacts/trades/positions/resource_usage，
     *           更新运行状态，结算或退还积分，释放配额。
     */
    @Transactional
    public BacktestResultAcceptance accept(String runId, BacktestResult result) {
        validate(runId, result);
        BacktestRunSnapshot run = runs.findByIdForUpdate(runId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        validateTaskCorrelation(runId, result);
        validateR8Metrics(result);
        if (!BacktestResultChecksum.sha256(objectMapper, result).equals(result.payloadSha256())) {
            throw new BacktestValidationException("回测结果 payload checksum 不匹配");
        }
        // 终态赢家已经完成退款/配额释放。迟到结果不得再落普通结果，更不能把 timed_out/failed/cancelled
        // 改写成成功或再次触发结算。SUCCEEDED 例外：事件可能先落终态，结果随后补齐并结算。
        if (isTerminal(run.status()) && run.status() != BacktestRunStatus.SUCCEEDED) {
            return new BacktestResultAcceptance(result.resultId(), false, true);
        }
        List<BacktestArtifact> validatedArtifacts = validateArtifacts(run, result);
        if (!results.insertIfAbsent(result)) return new BacktestResultAcceptance(result.resultId(), true);
        if (artifactRepository != null) {
            for (BacktestArtifact artifact : validatedArtifacts) artifactRepository.saveIfAbsent(artifact);
        }
        persistOptionalDetails(run, result);
        boolean canTransition = canRecordTerminalResult(run.status());
        if ("succeeded".equals(result.status())) {
            if (canTransition) {
                // 带读到的状态做谓词：并发下另一条回调已把运行推到终态时，这次不覆盖它的结论
                if (!runs.updateStatus(runId, run.status(), BacktestRunStatus.SUCCEEDED, 100, "result_persisted")) {
                    throw new IllegalStateException("回测结果无法推进到 succeeded: " + runId);
                }
            }
            if (pointsLedger != null) {
                pointsLedger.settle(run.ownerId(), runId, actualPoints(result, run), "backtest_succeeded");
            }
        } else {
            boolean timedOut = "timed_out".equals(result.status());
            if (canTransition) {
                if (!runs.updateStatus(runId, run.status(),
                        timedOut ? BacktestRunStatus.TIMED_OUT : BacktestRunStatus.FAILED,
                        100, timedOut ? "result_timed_out" : "result_failed")) {
                    throw new IllegalStateException("回测失败结果无法推进终态: " + runId);
                }
            }
            runs.recordErrorCode(runId, stableErrorCode(result.errorCode()));
            if (pointsLedger != null) {
                pointsLedger.refund(run.ownerId(), runId, timedOut ? "execution_timeout" : failureReason(result));
            }
        }
        if (quotaService != null) quotaService.release(run.ownerId(), runId);
        if (resourceUsage != null) {
            BacktestResourceUsage usage = BacktestResourceUsage.fromPayload(run.ownerId(), runId, result.runtime());
            if (usage != null) resourceUsage.upsert(usage);
        }
        return new BacktestResultAcceptance(result.resultId(), false);
    }

    private void persistOptionalDetails(BacktestRunSnapshot run, BacktestResult result) {
        if (!"succeeded".equals(result.status())) return;
        if (tradeDetails != null) tradeDetails.replaceForRun(run.runId(), run.ownerId(), extractTrades(result.series()));
        if (positionDetails != null) positionDetails.replaceForRun(run.runId(), run.ownerId(), extractPositions(result.series()));
    }

    private List<BacktestTrade> extractTrades(Map<String, Object> series) {
        List<BacktestTrade> output = new ArrayList<>();
        for (Map<?, ?> value : maps(series == null ? null : series.get("trades"))) {
            String tradeId = text(value, "tradeId");
            OffsetDateTime executedAt = offsetDateTime(value, "executedAt");
            String symbol = text(value, "symbol");
            String side = text(value, "side");
            if (tradeId == null || executedAt == null || symbol == null || side == null) continue;
            output.add(new BacktestTrade(tradeId, executedAt, symbol, text(value, "name"), side,
                    text(value, "positionEffect"), decimal(value, "quantity"), decimal(value, "price"),
                    decimal(value, "grossAmount"), decimal(value, "commission"), decimal(value, "tax"),
                    decimal(value, "slippage"), decimal(value, "netCashFlow"), decimal(value, "realizedPnl"),
                    text(value, "orderId")));
        }
        return List.copyOf(output);
    }

    private List<BacktestPositionDetail> extractPositions(Map<String, Object> series) {
        List<BacktestPositionDetail> output = new ArrayList<>();
        for (Map<?, ?> value : maps(series == null ? null : series.get("positions"))) {
            LocalDate date = localDate(value, "date");
            String symbol = text(value, "symbol");
            if (date == null || symbol == null) continue;
            output.add(new BacktestPositionDetail(date, symbol, text(value, "name"),
                    decimal(value, "quantity"), decimal(value, "marketValue"), decimal(value, "costBasis"),
                    decimal(value, "unrealizedPnl"), decimal(value, "weight")));
        }
        return List.copyOf(output);
    }

    private List<Map<?, ?>> maps(Object raw) {
        if (!(raw instanceof Iterable<?> iterable)) return List.of();
        List<Map<?, ?>> values = new ArrayList<>();
        for (Object value : iterable) if (value instanceof Map<?, ?> map) values.add(map);
        return values;
    }

    private String text(Map<?, ?> map, String key) {
        Object value = map.get(key);
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private BigDecimal decimal(Map<?, ?> map, String key) {
        Object value = map.get(key);
        if (value == null || value.toString().isBlank()) return null;
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private OffsetDateTime offsetDateTime(Map<?, ?> map, String key) {
        String value = text(map, key);
        if (value == null) return null;
        try {
            return OffsetDateTime.parse(value);
        } catch (RuntimeException ignored) {
            try {
                return LocalDate.parse(value).atStartOfDay().atOffset(java.time.ZoneOffset.UTC);
            } catch (RuntimeException ignoredDate) {
                return null;
            }
        }
    }

    private LocalDate localDate(Map<?, ?> map, String key) {
        String value = text(map, key);
        if (value == null) return null;
        try {
            return LocalDate.parse(value);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private java.math.BigDecimal actualPoints(BacktestResult result, BacktestRunSnapshot run) {
        Object value = result.runtime() == null ? null : result.runtime().get("actualPoints");
        if (value == null && result.runtime() != null) value = result.runtime().get("pointsUsed");
        if (value == null) return run.heldPoints() == null ? java.math.BigDecimal.ZERO : run.heldPoints();
        try {
            java.math.BigDecimal actual = new java.math.BigDecimal(value.toString());
            java.math.BigDecimal held = run.heldPoints() == null ? java.math.BigDecimal.ZERO : run.heldPoints();
            if (actual.signum() < 0 || actual.compareTo(held) > 0) {
                throw new BacktestValidationException("实际积分必须在 0 到冻结积分之间");
            }
            return actual;
        } catch (NumberFormatException exception) {
            throw new BacktestValidationException("实际积分格式不合法");
        }
    }

    /** 仅这些非终态可被结果回传推进为终态，避免覆盖已取消/已终态的运行。 */
    private static boolean canRecordTerminalResult(BacktestRunStatus status) {
        return status == BacktestRunStatus.CREATED
                || status == BacktestRunStatus.SUBMITTING
                || status == BacktestRunStatus.QUEUED
                || status == BacktestRunStatus.RUNNING
                || status == BacktestRunStatus.PERSISTING
                || status == BacktestRunStatus.CANCELLING;
    }

    private static boolean isTerminal(BacktestRunStatus status) {
        return status == BacktestRunStatus.SUCCEEDED || status == BacktestRunStatus.CANCELLED
                || status == BacktestRunStatus.FAILED || status == BacktestRunStatus.TIMED_OUT;
    }

    private static String stableErrorCode(String errorCode) {
        if (errorCode != null && errorCode.matches("[A-Z0-9_]{1,80}")) {
            return errorCode;
        }
        return "RESULT_FAILED";
    }

    private String failureReason(BacktestResult result) {
        Object reason = result.runtime() == null ? null : result.runtime().get("failureClass");
        return reason == null || reason.toString().isBlank() ? "execution_failed" : reason.toString();
    }

    /** 校验结果中的 Celery 任务 ID 与运行已关联的任务一致，防止串号。 */
    private void validateTaskCorrelation(String runId, BacktestResult result) {
        if (result.celeryTaskId() == null || result.celeryTaskId().isBlank()) return;
        String expected = runs.findCeleryTaskId(runId)
                .orElseThrow(() -> new BacktestValidationException("回测尚未关联 Celery 任务"));
        if (!expected.equals(result.celeryTaskId())) {
            throw new BacktestValidationException("Celery 任务与回测结果不匹配");
        }
    }

    /** R8（QWeSDK）结果的核心指标完整性校验：成功结果须含关键 summary 字段与 equityCurve。 */
    private void validateR8Metrics(BacktestResult result) {
        if (!"succeeded".equals(result.status())) return;
        boolean r8 = result.celeryTaskId() != null
                || (result.runtime() != null && result.runtime().containsKey("qwesdkVersion"));
        if (!r8) return;
        Map<String, Object> summary = result.summary() == null ? Map.of() : result.summary();
        for (String field : List.of("startValue", "endValue", "totalReturn", "maxDrawdown", "tradeCount")) {
            if (summary.get(field) == null) {
                throw new BacktestValidationException("回测结果缺少核心指标: " + field);
            }
        }
        if (result.series() == null || !(result.series().get("equityCurve") instanceof List<?>)) {
            throw new BacktestValidationException("回测结果缺少 equityCurve");
        }
    }

    @Transactional(readOnly = true)
    public Optional<BacktestResult> getForOwner(String runId, String ownerId) {
        return lookupForOwner(runId, ownerId).result();
    }

    /** 查询运行与结果；控制器据此区分“仍在持久化”和“已失败且不会再有结果”。 */
    @Transactional(readOnly = true)
    public ResultLookup lookupForOwner(String runId, String ownerId) {
        if (ownerId == null || ownerId.isBlank()) throw new BacktestValidationException("认证主体缺失");
        BacktestRunSnapshot run = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        Optional<BacktestResult> stored = results.findByRunId(runId);
        if (stored.isEmpty() || artifactRepository == null) return new ResultLookup(run, stored);
        Map<String, Object> artifacts = new LinkedHashMap<>();
        for (BacktestArtifact artifact : artifactRepository.findByRun(runId)) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("available", artifact.status() == BacktestArtifactStatus.AVAILABLE);
            view.put("status", artifact.status().wireValue());
            view.put("format", artifact.format());
            view.put("contentType", artifact.contentType());
            view.put("sizeBytes", artifact.sizeBytes());
            view.put("sha256", artifact.sha256());
            view.put("expiresAt", artifact.expiresAt());
            if (artifact.status() == BacktestArtifactStatus.AVAILABLE) {
                view.put("downloadUrl", "/api/v1/backtests/" + runId + "/artifacts/" + artifact.name());
            } else {
                view.put("downloadUrl", null);
            }
            artifacts.put(artifact.name(), view);
        }
        return new ResultLookup(run, stored.map(result -> result.withArtifacts(artifacts)));
    }

    private List<BacktestArtifact> validateArtifacts(BacktestRunSnapshot run, BacktestResult result) {
        if (result.artifacts() == null || result.artifacts().isEmpty()) return List.of();
        if (artifactRepository == null) throw new BacktestValidationException("artifact 存储未配置");
        List<BacktestArtifact> output = new ArrayList<>();
        OffsetDateTime now = result.generatedAt();
        for (Map.Entry<String, Object> entry : result.artifacts().entrySet()) {
            if (!(entry.getValue() instanceof Map<?, ?> raw)) {
                throw new BacktestValidationException("artifact 元数据不合法");
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            raw.forEach((key, value) -> payload.put(String.valueOf(key), value));
            output.add(BacktestArtifactValidator.fromPayload(run.runId(), run.ownerId(), entry.getKey(), payload, now));
        }
        return List.copyOf(output);
    }

    private void validate(String runId, BacktestResult result) {
        if (result == null || result.resultId() == null || result.resultId().isBlank()
                || !runId.equals(result.runId()) || !"1.0".equals(result.schemaVersion())
                || result.generatedAt() == null || result.payloadSha256() == null
                || (!"succeeded".equals(result.status()) && !"failed".equals(result.status())
                && !"timed_out".equals(result.status()))) {
            throw new BacktestValidationException("回测结果格式不合法");
        }
    }
}
