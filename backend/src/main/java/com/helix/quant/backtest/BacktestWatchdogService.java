package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.entitlement.BacktestQuotaService;
import com.helix.quant.entitlement.PointsLedgerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 回收长时间没有终态回调的回测，并在同一事务内完成退款、配额释放和终态留痕。 */
@Service
public class BacktestWatchdogService {
    private static final long DEFAULT_WALL_SECONDS = 3600L;

    private final BacktestRunRepository runs;
    private final BacktestEventRepository events;
    private final PointsLedgerRepository pointsLedger;
    private final BacktestQuotaService quotaService;
    private final OutboxEventRepository outbox;
    private final ObjectMapper objectMapper;
    private final BacktestWatchdogProperties properties;

    public BacktestWatchdogService(BacktestRunRepository runs,
                                   BacktestEventRepository events,
                                   PointsLedgerRepository pointsLedger,
                                   BacktestQuotaService quotaService,
                                   OutboxEventRepository outbox,
                                   ObjectMapper objectMapper,
                                   BacktestWatchdogProperties properties) {
        this.runs = runs;
        this.events = events;
        this.pointsLedger = pointsLedger;
        this.quotaService = quotaService;
        this.outbox = outbox;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /** 返回可能已过期的候选；这里不持锁，逐条回收时会重新读取并锁定运行。 */
    public List<BacktestWatchdogCandidate> findCandidates(OffsetDateTime now) {
        if (!properties.enabled()) return List.of();
        Duration shortest = minimum(properties.queuedTimeout(), properties.cancellingTimeout(), properties.activeGrace());
        return runs.findWatchdogCandidates(now.minus(shortest), properties.batchSize());
    }

    /** 尝试回收一个运行；条件更新保证只有赢家执行退款、配额释放与终态留痕。 */
    @Transactional
    public boolean recover(String runId, OffsetDateTime now) {
        Optional<BacktestWatchdogContext> loaded = runs.findWatchdogContextForUpdate(runId);
        if (loaded.isEmpty()) return false;
        BacktestWatchdogContext context = loaded.get();
        BacktestRunSnapshot run = context.run();
        if (!isWatchdogManaged(run.status()) || !isDue(context, now)) return false;

        boolean cancelling = run.status() == BacktestRunStatus.CANCELLING;
        BacktestRunStatus next = cancelling ? BacktestRunStatus.FAILED : BacktestRunStatus.TIMED_OUT;
        String stage = cancelling ? "cancellation_timeout" : "watchdog_timeout";
        String errorCode = cancelling ? "CANCELLATION_WATCHDOG_TIMEOUT" : "EXECUTION_WATCHDOG_TIMEOUT";
        if (!runs.markWatchdogTerminal(runId, run.status(), next, 100, stage, errorCode)) return false;

        pointsLedger.refund(run.ownerId(), runId,
                cancelling ? "cancellation_timeout" : "execution_timeout");
        quotaService.release(run.ownerId(), runId);
        recordTerminalEvent(run, next, stage, now, context);
        requestCancellationIfNeeded(run, stage, now);
        return true;
    }

    private boolean isDue(BacktestWatchdogContext context, OffsetDateTime now) {
        return switch (context.run().status()) {
            case QUEUED -> context.lastActivityAt().plus(properties.queuedTimeout()).isBefore(now);
            case CANCELLING -> context.lastActivityAt().plus(properties.cancellingTimeout()).isBefore(now);
            case RUNNING, PERSISTING -> context.executionStartedAt()
                    .plusSeconds(context.wallSeconds() > 0 ? context.wallSeconds() : DEFAULT_WALL_SECONDS)
                    .plus(properties.activeGrace())
                    .isBefore(now);
            default -> false;
        };
    }

    private void recordTerminalEvent(BacktestRunSnapshot run, BacktestRunStatus next,
                                     String stage, OffsetDateTime now, BacktestWatchdogContext context) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("level", "error");
        payload.put("stage", stage);
        payload.put("progress", 100);
        payload.put("message", "Backtest watchdog terminal recovery");
        payload.put("watchdog", true);
        payload.put("lastActivityAt", context.lastActivityAt());
        payload.put("executionStartedAt", context.executionStartedAt());
        payload.put("wallSeconds", context.wallSeconds());
        BacktestEvent event = new BacktestEvent("wevt_" + run.runId() + "_" + stage,
                run.runId(), null, events.nextSequence(run.runId()), now,
                next.name().toLowerCase(), payload, BacktestEventPayloadChecksum.sha256(objectMapper, payload));
        events.insertIfAbsent(event);
    }

    private void requestCancellationIfNeeded(BacktestRunSnapshot run, String reason, OffsetDateTime now) {
        if (run.status() == BacktestRunStatus.CANCELLING) return;
        Optional<String> taskId = runs.findCeleryTaskId(run.runId());
        if (taskId == null || taskId.isEmpty()) return;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", run.runId());
        payload.put("ownerId", run.ownerId());
        payload.put("celeryTaskId", taskId.get());
        payload.put("reason", reason);
        payload.put("requestedAt", now);
        outbox.insert(new OutboxEvent("obx_" + run.runId() + "_watchdog_cancel",
                "backtest_run", run.runId(), "BACKTEST_CANCEL_REQUESTED", payload, now));
    }

    private static boolean isWatchdogManaged(BacktestRunStatus status) {
        return status == BacktestRunStatus.QUEUED || status == BacktestRunStatus.RUNNING
                || status == BacktestRunStatus.PERSISTING || status == BacktestRunStatus.CANCELLING;
    }

    private static Duration minimum(Duration... values) {
        Duration result = values[0];
        for (int i = 1; i < values.length; i++) if (values[i].compareTo(result) < 0) result = values[i];
        return result;
    }
}
