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

@Service
public class SimulatorCatchUpJobService {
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
                "simcatch_" + UUID.randomUUID().toString().replace("-", ""), ownerId, sessionId,
                plannedDates.isEmpty() ? "SUCCEEDED" : "QUEUED", plannedDates, 0, null, null,
                plannedDates.isEmpty() ? "CAUGHT_UP" : null, now, now, null, null);
        return SimulatorCatchUpJobCreateResponse.from(jobs.insert(job));
    }

    public SimulatorCatchUpJobResponse get(String ownerId, String sessionId, String jobId) {
        sessions.findByIdForOwner(sessionId, ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));
        SimulatorCatchUpJobRecord job = jobs.findByIdForSession(sessionId, jobId)
                .orElseThrow(() -> new SimulatorNotFoundException(jobId));
        return SimulatorCatchUpJobResponse.from(job);
    }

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

    private void processClaimed(SimulatorCatchUpJobRecord job, String claimToken) {
        SimulatorSessionRecord session = sessions.findById(job.sessionId())
                .orElseThrow(() -> new SimulatorNotFoundException(job.sessionId()));

        SimulatorDayAdvanceRecord advance = job.currentAdvanceId() == null ? null
                : dayAdvances.findById(job.currentAdvanceId()).orElse(null);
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
            Optional<SimulatorDayAdvanceRecord> existing = dayAdvances.findBySessionAndTradeDate(session.id(), date);
            if (existing.isEmpty() && dayAdvances.findInFlight(session.id()).isPresent()) {
                return;
            }
            if (existing.isPresent()) {
                advance = existing.get();
                if (!jobs.attachAdvance(job.id(), claimToken, date, advance.id())) {
                    return;
                }
            } else {
                try {
                    advance = advances.prepareAndAttachAdvanceForJob(session, date, job.id(), claimToken);
                } catch (SimulatorValidationException exception) {
                    SimulatorSessionRecord latest = sessions.findById(session.id()).orElse(session);
                    if (!"RUNNING".equals(latest.status())) {
                        jobs.finish(job.id(), claimToken, "CANCELLED", "SESSION_" + latest.status());
                        return;
                    }
                    throw exception;
                }
            }
        }

        if ("SUCCEEDED".equalsIgnoreCase(advance.status())) {
            String sessionStatus = sessions.findById(session.id()).map(SimulatorSessionRecord::status).orElse("STOPPED");
            jobs.completeAdvance(advance.id(), sessionStatus);
        } else if ("FAILED".equalsIgnoreCase(advance.status()) || "CANCELLED".equalsIgnoreCase(advance.status())) {
            jobs.failAdvance(advance.id(), advance.errorCode() == null ? "ADVANCE_FAILED" : advance.errorCode());
        } else if ("QUEUED".equalsIgnoreCase(advance.status())) {
            // The persisted ID makes a restart here resume this exact day with Gateway idempotency.
            advances.submitPreparedAdvance(advance.id());
        }
    }
}
