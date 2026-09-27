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

    @Transactional
    public BacktestEventAcceptance accept(String runId, BacktestEvent event) {
        if (event == null || !runId.equals(event.runId()) || event.eventId() == null || event.eventId().isBlank()
                || event.sequence() < 0 || event.type() == null || event.type().isBlank()) {
            throw new BacktestValidationException("回测事件格式不合法");
        }
        if (!BacktestEventPayloadChecksum.sha256(objectMapper, event.payload()).equals(event.payloadSha256())) {
            throw new BacktestValidationException("回测事件 payload checksum 不匹配");
        }
        BacktestRunSnapshot current = runs.findById(runId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        validateTaskCorrelation(runId, event);
        if (!events.insertIfAbsent(event)) return new BacktestEventAcceptance(event.eventId(), true);

        BacktestRunStatus next = statusFor(event.type());
        String stage = stageOf(event);
        int progress = progress(event.payload()).orElse(current.progress());
        progress = Math.max(current.progress(), Math.min(100, progress));
        if (next == null || !canAdvance(current.status(), next)) {
            if ("progress".equalsIgnoreCase(event.type()) && !isTerminal(current.status())) {
                runs.updateStatus(runId, current.status(), progress, stage);
            }
            return new BacktestEventAcceptance(event.eventId(), false);
        }
        runs.updateStatus(runId, next, progress, stage);
        if (isTerminal(next)) {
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
        try {
            return BacktestRunStatus.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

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
}
