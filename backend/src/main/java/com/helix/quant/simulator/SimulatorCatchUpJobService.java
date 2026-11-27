package com.helix.quant.simulator;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.helix.quant.system.Ids;

/**
 * 异步 catch-up 任务服务：创建补推进任务，并由调度器逐日驱动其推进。
 *
 * <p>并发模型：{@link #advanceOneJobPass} 通过租约（claimToken + {@code CLAIM_LEASE}）认领任务，
 * 处理完无论成败都释放租约；推进记录先落库再调用 Gateway，使进程重启后能凭已存 ID 幂等续跑。</p>
 */
@Service
public class SimulatorCatchUpJobService {
    /** 任务租约时长；超过该时长未续期即可被其它实例接管。 */
    private static final Duration CLAIM_LEASE = Duration.ofSeconds(30);

    private final SimulatorCatchUpJobRepository jobs;
    private final SimulatorSessionRepository sessions;
    private final SimulatorAdvanceService advances;
    private final SimulatorDayAdvanceRepository dayAdvances;
    private final Clock clock;

    @Autowired
    public SimulatorCatchUpJobService(SimulatorCatchUpJobRepository jobs,
                                      SimulatorSessionRepository sessions,
                                      SimulatorAdvanceService advances,
                                      SimulatorDayAdvanceRepository dayAdvances) {
        this(jobs, sessions, advances, dayAdvances, Clock.systemUTC());
    }

    SimulatorCatchUpJobService(SimulatorCatchUpJobRepository jobs,
                               SimulatorSessionRepository sessions,
                               SimulatorAdvanceService advances,
                               Clock clock) {
        this(jobs, sessions, advances, null, clock);
    }

    SimulatorCatchUpJobService(SimulatorCatchUpJobRepository jobs,
                               SimulatorSessionRepository sessions,
                               SimulatorAdvanceService advances,
                               SimulatorDayAdvanceRepository dayAdvances,
                               Clock clock) {
        this.jobs = jobs;
        this.sessions = sessions;
        this.advances = advances;
        this.dayAdvances = dayAdvances;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    /** 为 RUNNING 会话创建补推进任务；已有活跃任务时直接返回该任务（幂等）。 */
    @Transactional
    public SimulatorCatchUpJobCreateResponse create(String ownerId, String sessionId, Integer maxDays) {
        SimulatorSessionRecord session = sessions.findByIdForOwner(sessionId, ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));
        if (!"RUNNING".equals(session.status())) {
            throw new SimulatorValidationException("仅 RUNNING 会话可 catch-up");
        }
        Optional<SimulatorCatchUpJobRecord> active = jobs.findActiveBySession(sessionId);
        if (active.isPresent()) {
            return SimulatorCatchUpJobCreateResponse.from(active.get());
        }

        int limit = maxDays == null ? SimulatorAdvanceService.MAX_CATCH_UP_DAYS
                : Math.min(Math.max(maxDays, 1), SimulatorAdvanceService.MAX_CATCH_UP_DAYS);
        List<LocalDate> plannedDates = advances.plannedCatchUpDates(session, limit);
        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
        SimulatorCatchUpJobRecord job = new SimulatorCatchUpJobRecord(
                Ids.generate("simcatch_"), ownerId, sessionId,
                plannedDates.isEmpty() ? "SUCCEEDED" : "QUEUED", plannedDates, 0, null, null,
                plannedDates.isEmpty() ? "CAUGHT_UP" : null, now, now, null, null);
        return SimulatorCatchUpJobCreateResponse.from(jobs.insert(job));
    }

    /** 查询任务状态（先校验会话归属当前用户）。 */
    public SimulatorCatchUpJobResponse get(String ownerId, String sessionId, String jobId) {
        sessions.findByIdForOwner(sessionId, ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));
        SimulatorCatchUpJobRecord job = jobs.findByIdForSession(sessionId, jobId)
                .orElseThrow(() -> new SimulatorNotFoundException(jobId));
        return SimulatorCatchUpJobResponse.from(job);
    }

    /** 认领并推进一个任务的一天；无可认领任务时直接返回。无论成败都释放租约。 */
    public void advanceOneJobPass() {
        String claimToken = UUID.randomUUID().toString();
        Optional<SimulatorCatchUpJobRecord> claimed = jobs.claimNext(claimToken, CLAIM_LEASE);
        if (claimed.isEmpty()) {
            return;
        }
        SimulatorCatchUpJobRecord job = claimed.get();
        try {
            processClaimed(job, claimToken);
        } finally {
            jobs.releaseClaim(job.id(), claimToken);
        }
    }

    /** 处理已认领任务：无进行中推进则准备并提交一天，否则依据既有推进状态收尾。 */
    private void processClaimed(SimulatorCatchUpJobRecord job, String claimToken) {
        SimulatorSessionRecord session = sessions.findById(job.sessionId())
                .orElseThrow(() -> new SimulatorNotFoundException(job.sessionId()));

        SimulatorDayAdvanceRecord advance = job.currentAdvanceId() == null ? null
                : dayAdvances.findById(job.currentAdvanceId()).orElse(null);
        // 任务引用的推进记录已丢失（如数据被清理）：直接判失败，避免任务卡死
        if (advance == null && job.currentAdvanceId() != null) {
            jobs.failAdvance(job.currentAdvanceId(), "ADVANCE_RECORD_MISSING");
            return;
        }

        if (advance == null) {
            if (!"RUNNING".equals(session.status())) {
                jobs.finish(job.id(), claimToken, "CANCELLED", "SESSION_" + session.status());
                return;
            }
            if (job.completedDays() >= job.plannedDates().size()) {
                jobs.finish(job.id(), claimToken, "SUCCEEDED", "COMPLETED");
                return;
            }
            LocalDate date = job.plannedDates().get(job.completedDays());
            // 该交易日尚无推进但已有别的推进在飞（如自动调度）：本轮让位，下轮再试
            if (dayAdvances.findBySessionAndTradeDate(session.id(), date).isEmpty()
                    && dayAdvances.findInFlight(session.id()).isPresent()) {
                return;
            }
            try {
                advance = advances.prepareAndAttachAdvanceForJob(session, date, job.id(), claimToken);
            } catch (SimulatorNonTradingDayException exception) {
                // 旧计划命中休市日（如部署前已建活跃任务）：以 STALE_CATCH_UP_PLAN 结束，
                // 不创建新的推进记录，提示用户重新发起「推进到最新」。
                jobs.finish(job.id(), claimToken, "FAILED", "STALE_CATCH_UP_PLAN");
                return;
            } catch (SimulatorTradingCalendarException exception) {
                jobs.finish(job.id(), claimToken, "FAILED", exception.status());
                return;
            } catch (SimulatorValidationException exception) {
                SimulatorSessionRecord latest = sessions.findById(session.id()).orElse(session);
                if (!"RUNNING".equals(latest.status())) {
                    jobs.finish(job.id(), claimToken, "CANCELLED", "SESSION_" + latest.status());
                    return;
                }
                throw exception;
            }
        }

        if ("SUCCEEDED".equalsIgnoreCase(advance.status())) {
            String sessionStatus = sessions.findById(session.id()).map(SimulatorSessionRecord::status).orElse("STOPPED");
            jobs.completeAdvance(advance.id(), sessionStatus);
        } else if ("FAILED".equalsIgnoreCase(advance.status()) || "CANCELLED".equalsIgnoreCase(advance.status())) {
            // 失败日的处置已由 SimulatorAdvanceService.accept 决定（DATASET_NOT_READY 走
            // skipAdvance 跳过该日，其余走 failAdvance 终止任务）。这里只兜底：若回调尚未
            // 处置过（例如推进记录是历史遗留的），按失败终止任务。
            jobs.failAdvance(advance.id(), advance.errorCode() == null ? "ADVANCE_FAILED" : advance.errorCode());
        } else if ("QUEUED".equalsIgnoreCase(advance.status())) {
            // The persisted ID makes a restart here resume this exact day with Gateway idempotency.
            advances.submitPreparedAdvance(advance.id());
        }
    }
}
