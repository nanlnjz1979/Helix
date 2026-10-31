package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import com.helix.quant.entitlement.PointsLedgerRepository;
import com.helix.quant.entitlement.BacktestQuotaService;

/**
 * 回测事件接收与状态推进服务。
 *
 * <p>{@link #accept} 处理执行侧回调：校验事件格式与 payload 校验和、校验 Celery 任务关联、
 * 幂等写入，然后按状态机推进运行状态与进度。到达终态时释放配额、落资源用量，并按需退还
 * 积分（仅非 SUCCEEDED）。</p>
 *
 * <p>多套构造器用于不同装配场景注入可选依赖（积分台账/配额/资源用量），为 null 时跳过对应副作用。</p>
 */
@Service
public class BacktestEventService {
    private final BacktestEventRepository events;
    private final BacktestRunRepository runs;
    private final ObjectMapper objectMapper;
    private final PointsLedgerRepository pointsLedger;
    private final BacktestQuotaService quotaService;
    private final BacktestResourceUsageRepository resourceUsage;

    public BacktestEventService(BacktestEventRepository events, BacktestRunRepository runs) {
        this(events, runs, new ObjectMapper().findAndRegisterModules(), null, null, null);
    }

    public BacktestEventService(BacktestEventRepository events, BacktestRunRepository runs, ObjectMapper objectMapper) {
        this(events, runs, objectMapper, null, null, null);
    }

    @Autowired
    public BacktestEventService(BacktestEventRepository events, BacktestRunRepository runs,
                                ObjectMapper objectMapper, PointsLedgerRepository pointsLedger,
                                BacktestQuotaService quotaService, BacktestResourceUsageRepository resourceUsage) {
        this.events = events;
        this.runs = runs;
        this.objectMapper = objectMapper;
        this.pointsLedger = pointsLedger;
        this.quotaService = quotaService;
        this.resourceUsage = resourceUsage;
    }

    public BacktestEventService(BacktestEventRepository events, BacktestRunRepository runs,
                                ObjectMapper objectMapper, PointsLedgerRepository pointsLedger) {
        this(events, runs, objectMapper, pointsLedger, null, null);
    }

    /**
     * 接收一条回测事件并据此推进运行状态（幂等，单事务）。
     *
     * @param runId 运行 ID，必须与事件内 runId 一致
     * @return 接收结果；{@code duplicate=true} 表示事件已存在、未重复处理
     * @throws BacktestValidationException 事件格式不合法、payload 校验和不匹配、或 Celery 任务不匹配
     * @throws BacktestNotFoundException 运行不存在
     */
    @Transactional
    public BacktestEventAcceptance accept(String runId, BacktestEvent event) {
        if (event == null || !runId.equals(event.runId()) || event.eventId() == null || event.eventId().isBlank()
                || event.sequence() < 0 || event.type() == null || event.type().isBlank()) {
            throw new BacktestValidationException("回测事件格式不合法");
        }
        if (!BacktestEventPayloadChecksum.sha256(objectMapper, event.payload()).equals(event.payloadSha256())) {
            throw new BacktestValidationException("回测事件 payload checksum 不匹配");
        }
        BacktestRunSnapshot current = runs.findByIdForUpdate(runId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        validateTaskCorrelation(runId, event);
        if (!events.insertIfAbsent(event)) return new BacktestEventAcceptance(event.eventId(), true);

        BacktestRunStatus next = statusFor(event.type());
        String stage = stageOf(event);
        int progress = progress(event.payload()).orElse(current.progress());
        progress = Math.max(current.progress(), Math.min(100, progress));
        if (next == null || !canAdvance(current.status(), next)) {
            if ("progress".equalsIgnoreCase(event.type()) && !isTerminal(current.status())) {
                // 只刷新进度：同样带上读到的状态，并发下状态已被推进时这次刷新作废，不能把状态改回去
                runs.updateStatus(runId, current.status(), current.status(), progress, stage);
            }
            return new BacktestEventAcceptance(event.eventId(), false);
        }
        if (!runs.updateStatus(runId, current.status(), next, progress, stage)) {
            // 状态已被并发事件推进（典型是一条 failed 已经落库，这条 running 才到）。
            // 事件本身已入库留痕，但迁移和副作用都归赢家，这里不能再结算一次。
            return new BacktestEventAcceptance(event.eventId(), false);
        }
        if (isTerminal(next)) {
            if (next == BacktestRunStatus.FAILED || next == BacktestRunStatus.TIMED_OUT) {
                runs.recordErrorCode(runId, terminalErrorCode(next, event.payload()));
            }
            if (quotaService != null) quotaService.release(current.ownerId(), runId);
            if (resourceUsage != null) {
                BacktestResourceUsage usage = BacktestResourceUsage.fromPayload(current.ownerId(), runId, event.payload());
                if (usage != null) resourceUsage.upsert(usage);
            }
            if (pointsLedger != null && next != BacktestRunStatus.SUCCEEDED) {
                pointsLedger.refund(current.ownerId(), runId, event.type().toLowerCase(Locale.ROOT));
            }
        }
        return new BacktestEventAcceptance(event.eventId(), false);
    }

    /**
     * 校验回调携带的 Celery 任务 ID 与该运行已记录的任务一致，防止跨运行串扰。
     * 回调未带任务 ID 时跳过校验。
     */
    private void validateTaskCorrelation(String runId, BacktestEvent event) {
        String callbackTaskId = event.celeryTaskId();
        if (callbackTaskId == null && event.payload() != null && event.payload().get("celeryTaskId") != null) {
            callbackTaskId = String.valueOf(event.payload().get("celeryTaskId"));
        }
        if (callbackTaskId == null || callbackTaskId.isBlank()) return;
        String expected = runs.findCeleryTaskId(runId)
                .orElseThrow(() -> new BacktestValidationException("回测尚未关联 Celery 任务"));
        if (!expected.equals(callbackTaskId)) {
            throw new BacktestValidationException("Celery 任务与回测不匹配");
        }
    }

    private static BacktestRunStatus statusFor(String type) {
        String normalized = type.trim().toUpperCase(Locale.ROOT);
        // Worker 的 succeeded 只表示计算与结果上传结束；结果正文仍可能正在跨进程传输。
        // 回测必须停在 persisting，直到 BacktestResultService 完成校验和落库后才能进入 succeeded。
        if ("SUCCEEDED".equals(normalized)) return BacktestRunStatus.PERSISTING;
        try {
            return BacktestRunStatus.valueOf(normalized);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /** 运行状态机：判断是否允许从 current 迁移到 next。终态不再接受任何迁移。 */
    private static boolean canAdvance(BacktestRunStatus current, BacktestRunStatus next) {
        if (current == next) return true;
        if (isTerminal(current)) return false;
        return switch (current) {
            case CREATED -> next == BacktestRunStatus.SUBMITTING || next == BacktestRunStatus.QUEUED
                    || next == BacktestRunStatus.FAILED || next == BacktestRunStatus.TIMED_OUT;
            case SUBMITTING -> next == BacktestRunStatus.QUEUED || next == BacktestRunStatus.RUNNING
                    || next == BacktestRunStatus.CANCELLING || next == BacktestRunStatus.FAILED
                    || next == BacktestRunStatus.TIMED_OUT;
            case QUEUED -> next == BacktestRunStatus.RUNNING || next == BacktestRunStatus.CANCELLING
                    || next == BacktestRunStatus.FAILED || next == BacktestRunStatus.TIMED_OUT;
            case RUNNING -> next == BacktestRunStatus.PERSISTING || next == BacktestRunStatus.CANCELLING
                    || next == BacktestRunStatus.FAILED || next == BacktestRunStatus.TIMED_OUT;
            case PERSISTING -> next == BacktestRunStatus.SUCCEEDED || next == BacktestRunStatus.FAILED
                    || next == BacktestRunStatus.TIMED_OUT;
            case CANCELLING -> next == BacktestRunStatus.CANCELLED || next == BacktestRunStatus.FAILED;
            default -> false;
        };
    }

    private static boolean isTerminal(BacktestRunStatus status) {
        return status == BacktestRunStatus.SUCCEEDED || status == BacktestRunStatus.CANCELLED
                || status == BacktestRunStatus.FAILED || status == BacktestRunStatus.TIMED_OUT;
    }

    private static String stageOf(BacktestEvent event) {
        if (event.payload() != null && event.payload().get("stage") instanceof String stage && !stage.isBlank()) {
            return stage;
        }
        return event.type();
    }

    private static Optional<Integer> progress(Map<String, Object> payload) {
        if (payload == null || payload.get("progress") == null) return Optional.empty();
        Object value = payload.get("progress");
        if (value instanceof Number number) return Optional.of(number.intValue());
        try { return Optional.of(Integer.parseInt(value.toString())); }
        catch (NumberFormatException ignored) { return Optional.empty(); }
    }

    private static String terminalErrorCode(BacktestRunStatus status, Map<String, Object> payload) {
        Object value = payload == null ? null : payload.get("errorCode");
        if (value != null && value.toString().matches("[A-Z0-9_]{1,80}")) return value.toString();
        return status == BacktestRunStatus.TIMED_OUT ? "BACKTEST_TIMED_OUT" : "BACKTEST_FAILED";
    }
}
