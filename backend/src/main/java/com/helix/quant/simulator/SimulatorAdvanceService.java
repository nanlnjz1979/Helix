package com.helix.quant.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.backtest.BacktestCatalogRepository;
import com.helix.quant.dataset.ExecutionManifestProjection;
import com.helix.quant.backtest.DatasetVersionRecord;
import com.helix.quant.notification.NotificationService;
import com.helix.quant.system.Ids;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 模拟日推进的核心服务：向 Execution Gateway 提交单日执行、受理其回调并落账。
 *
 * <p>关键不变量：</p>
 * <ul>
 *   <li>仅 RUNNING 会话可推进；同一会话同一时刻只允许一个进行中推进（幂等键 sessionId:tradeDate）。</li>
 *   <li>回调落账以 {@code portfolioStateVersion} 乐观锁串行化，成功后版本 +1；重复回调按幂等受理。</li>
 *   <li>多个构造器用于测试与逐步引入依赖；缺省依赖以安全默认值兜底（如空网关、系统时钟）。</li>
 * </ul>
 */
@Service
public class SimulatorAdvanceService {
    /** 单次 catch-up 允许推进的交易日数上限。 */
    public static final int MAX_CATCH_UP_DAYS = 20;

    private final SimulatorDayAdvanceRepository advances;
    private final SimulatorSessionRepository sessions;
    private final SimulatorLedgerRepository ledger;
    private final SimulatorGatewayClient gateway;
    private final SimulatorAdvanceWaiter waiter;
    private final SimulatorRiskEvaluator riskEvaluator;
    private final NotificationService notifications;
    private final Clock clock;
    /** 执行投影只需要字段筛选与哈希计算，用静态实例即可，无需注入容器 bean。 */
    private static final ObjectMapper MANIFEST_MAPPER = new ObjectMapper();

    private final BacktestCatalogRepository catalog;
    private final SimulatorCatchUpJobRepository catchUpJobs;

    public SimulatorAdvanceService(SimulatorDayAdvanceRepository advances,
                                   SimulatorSessionRepository sessions,
                                   SimulatorLedgerRepository ledger) {
        this(advances, sessions, ledger, (advanceId, spec, key) -> {
            throw new IllegalStateException("Execution Gateway 尚未配置");
        }, null, new SimulatorRiskEvaluator(), null, Clock.systemUTC(), null, null);
    }

    public SimulatorAdvanceService(SimulatorDayAdvanceRepository advances,
                                   SimulatorSessionRepository sessions,
                                   SimulatorLedgerRepository ledger,
                                   SimulatorGatewayClient gateway) {
        this(advances, sessions, ledger, gateway, null, new SimulatorRiskEvaluator(), null,
                Clock.systemUTC(), null, null);
    }

    public SimulatorAdvanceService(SimulatorDayAdvanceRepository advances,
                                   SimulatorSessionRepository sessions,
                                   SimulatorLedgerRepository ledger,
                                   SimulatorGatewayClient gateway,
                                   SimulatorAdvanceWaiter waiter,
                                   SimulatorRiskEvaluator riskEvaluator,
                                   NotificationService notifications,
                                   Clock clock) {
        this(advances, sessions, ledger, gateway, waiter, riskEvaluator, notifications, clock, null, null);
    }

    @Autowired
    public SimulatorAdvanceService(SimulatorDayAdvanceRepository advances,
                                   SimulatorSessionRepository sessions,
                                   SimulatorLedgerRepository ledger,
                                   SimulatorGatewayClient gateway,
                                   SimulatorAdvanceWaiter waiter,
                                   SimulatorRiskEvaluator riskEvaluator,
                                   NotificationService notifications,
                                   BacktestCatalogRepository catalog,
                                   SimulatorCatchUpJobRepository catchUpJobs) {
        this(advances, sessions, ledger, gateway, waiter, riskEvaluator, notifications,
                Clock.systemUTC(), catalog, catchUpJobs);
    }

    public SimulatorAdvanceService(SimulatorDayAdvanceRepository advances,
                                   SimulatorSessionRepository sessions,
                                   SimulatorLedgerRepository ledger,
                                   SimulatorGatewayClient gateway,
                                   SimulatorAdvanceWaiter waiter,
                                   SimulatorRiskEvaluator riskEvaluator,
                                   NotificationService notifications,
                                   BacktestCatalogRepository catalog) {
        this(advances, sessions, ledger, gateway, waiter, riskEvaluator, notifications,
                Clock.systemUTC(), catalog, null);
    }

    public SimulatorAdvanceService(SimulatorDayAdvanceRepository advances,
                                   SimulatorSessionRepository sessions,
                                   SimulatorLedgerRepository ledger,
                                   SimulatorGatewayClient gateway,
                                   SimulatorAdvanceWaiter waiter,
                                   SimulatorRiskEvaluator riskEvaluator,
                                   NotificationService notifications,
                                   Clock clock,
                                   BacktestCatalogRepository catalog) {
        this(advances, sessions, ledger, gateway, waiter, riskEvaluator, notifications, clock, catalog, null);
    }

    public SimulatorAdvanceService(SimulatorDayAdvanceRepository advances,
                                   SimulatorSessionRepository sessions,
                                   SimulatorLedgerRepository ledger,
                                   SimulatorGatewayClient gateway,
                                   SimulatorAdvanceWaiter waiter,
                                   SimulatorRiskEvaluator riskEvaluator,
                                   NotificationService notifications,
                                   Clock clock,
                                   BacktestCatalogRepository catalog,
                                   SimulatorCatchUpJobRepository catchUpJobs) {
        this.advances = advances;
        this.sessions = sessions;
        this.ledger = ledger;
        this.gateway = gateway;
        this.waiter = waiter;
        this.riskEvaluator = riskEvaluator == null ? new SimulatorRiskEvaluator() : riskEvaluator;
        this.notifications = notifications;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.catalog = catalog;
        this.catchUpJobs = catchUpJobs;
    }

    /** 面向用户的推进入口：校验归属后委托 {@link #requestAdvanceForSession}。 */
    @Transactional
    public SimulatorAdvanceResponse requestAdvance(String ownerId, String sessionId,
                                                   CreateSimulatorAdvanceRequest request) {
        SimulatorSessionRecord session = sessions.findByIdForOwner(sessionId, ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));
        return requestAdvanceForSession(session, request == null ? null : request.tradeDate());
    }

    /**
     * 为已加载的会话提交某交易日的推进。
     *
     * <p>幂等与状态机：该交易日已有推进时，SUCCEEDED/QUEUED/RUNNING 直接返回既有记录；
     * FAILED/CANCELLED 走重试（{@link #submitExisting}）；否则新建 QUEUED 记录再提交 Gateway。</p>
     */
    @Transactional
    SimulatorAdvanceResponse requestAdvanceForSession(SimulatorSessionRecord session, LocalDate tradeDateHint) {
        if (!"RUNNING".equals(session.status())) {
            throw new SimulatorValidationException("仅 RUNNING 会话可推进");
        }
        LocalDate tradeDate = resolveTradeDate(session, tradeDateHint);
        if (!SimulatorSessionService.isWeekday(tradeDate)) {
            throw new SimulatorValidationException("tradeDate 必须是交易日");
        }
        LocalDate latestAllowed = latestAllowedTradeDate(session);
        if (tradeDate.isAfter(latestAllowed)) {
            // 上限来自该数据集 id 下最新就绪版本。仍超限说明连最新版本也还没覆盖该交易日，
            // 例如会话建在「回测结束下一交易日」，而该日的完整行情尚未发布。
            // 这时给可执行的指引，而不是只甩一个日期。
            throw new SimulatorValidationException(
                    "tradeDate " + tradeDate + " 超出数据集当前最新完整交易日 " + latestAllowed
                            + "。请等待数据发布新版本后重试；若该交易日始终无法推进，"
                            + "请改用覆盖该日期的回测重建会话。");
        }
        Optional<SimulatorDayAdvanceRecord> existingDay = advances.findBySessionAndTradeDate(session.id(), tradeDate);
        if (existingDay.isPresent()) {
            SimulatorDayAdvanceRecord existing = existingDay.get();
            if ("SUCCEEDED".equalsIgnoreCase(existing.status())) {
                return SimulatorAdvanceResponse.from(existing);
            }
            if ("QUEUED".equalsIgnoreCase(existing.status()) || "RUNNING".equalsIgnoreCase(existing.status())) {
                return SimulatorAdvanceResponse.from(existing);
            }
            return submitExisting(session, existing, tradeDate);
        }
        if (advances.findInFlight(session.id()).isPresent()) {
            throw new SimulatorAdvanceInFlightException(session.id());
        }

        String advanceId = Ids.generate("simadv_");
        String idempotencyKey = session.id() + ":" + tradeDate;
        Map<String, Object> simDaySpec = buildSimDaySpec(session, advanceId, tradeDate, idempotencyKey);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        SimulatorDayAdvanceRecord queued = new SimulatorDayAdvanceRecord(
                advanceId, session.id(), tradeDate, "QUEUED", idempotencyKey, simDaySpec,
                null, null, null, null, session.portfolioStateVersion(), null, now, null);
        advances.insert(queued);
        return submitToGateway(advanceId, simDaySpec, idempotencyKey);
    }

    /** 复用既有（失败/取消）推进记录，重置为 QUEUED 后重新提交 Gateway。 */
    private SimulatorAdvanceResponse submitExisting(SimulatorSessionRecord session,
                                                    SimulatorDayAdvanceRecord existing,
                                                    LocalDate tradeDate) {
        String idempotencyKey = existing.idempotencyKey() == null
                ? session.id() + ":" + tradeDate : existing.idempotencyKey();
        Map<String, Object> simDaySpec = buildSimDaySpec(session, existing.id(), tradeDate, idempotencyKey);
        advances.requeueFailed(existing.id(), simDaySpec, session.portfolioStateVersion());
        return submitToGateway(existing.id(), simDaySpec, idempotencyKey);
    }

    /** 提交 Gateway 并记录关联信息；提交异常时把推进标记为 GATEWAY_SUBMIT_FAILED。 */
    private SimulatorAdvanceResponse submitToGateway(String advanceId, Map<String, Object> simDaySpec,
                                                     String idempotencyKey) {
        try {
            var submission = gateway.submitSimDay(advanceId, simDaySpec, idempotencyKey);
            advances.attachGateway(advanceId, submission.gatewayRequestId(), submission.celeryTaskId());
            advances.markRunning(advanceId);
        } catch (RuntimeException exception) {
            advances.markFailed(advanceId, "GATEWAY_SUBMIT_FAILED",
                    Map.of("message", String.valueOf(exception.getMessage())));
        }
        return SimulatorAdvanceResponse.from(advances.findById(advanceId)
                .orElseThrow(() -> new SimulatorNotFoundException(advanceId)));
    }

    /** The job scheduler persists the advance and job link before making this external call. */
    @Transactional
    public SimulatorDayAdvanceRecord prepareAndAttachAdvanceForJob(SimulatorSessionRecord session,
                                                                   LocalDate tradeDate,
                                                                   String jobId,
                                                                   String claimToken) {
        String sessionId = session.id();
        session = sessions.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));
        if (!"RUNNING".equals(session.status())) {
            throw new SimulatorValidationException("仅 RUNNING 会话可推进");
        }
        SimulatorDayAdvanceRecord advance = prepareAdvanceForLockedSession(session, tradeDate);
        if (catchUpJobs == null || !catchUpJobs.attachAdvance(jobId, claimToken, tradeDate, advance.id())) {
            throw new SimulatorStateConflictException(jobId);
        }
        return advance;
    }

    /** 在已加行锁的会话上准备推进记录（复用既有失败记录或新建 QUEUED）。 */
    private SimulatorDayAdvanceRecord prepareAdvanceForLockedSession(SimulatorSessionRecord session,
                                                                      LocalDate tradeDate) {
        LocalDate latestAllowed = latestAllowedTradeDate(session);
        if (tradeDate.isAfter(latestAllowed)) {
            // 上限来自该数据集 id 下最新就绪版本。仍超限说明连最新版本也还没覆盖该交易日，
            // 例如会话建在「回测结束下一交易日」，而该日的完整行情尚未发布。
            // 这时给可执行的指引，而不是只甩一个日期。
            throw new SimulatorValidationException(
                    "tradeDate " + tradeDate + " 超出数据集当前最新完整交易日 " + latestAllowed
                            + "。请等待数据发布新版本后重试；若该交易日始终无法推进，"
                            + "请改用覆盖该日期的回测重建会话。");
        }
        Optional<SimulatorDayAdvanceRecord> existing = advances.findBySessionAndTradeDate(session.id(), tradeDate);
        if (existing.isPresent()) {
            SimulatorDayAdvanceRecord current = existing.get();
            if ("FAILED".equalsIgnoreCase(current.status()) || "CANCELLED".equalsIgnoreCase(current.status())) {
                String key = current.idempotencyKey() == null
                        ? session.id() + ":" + tradeDate : current.idempotencyKey();
                advances.requeueFailed(current.id(), buildSimDaySpec(session, current.id(), tradeDate, key),
                        session.portfolioStateVersion());
                return advances.findById(current.id()).orElseThrow(() -> new SimulatorNotFoundException(current.id()));
            }
            return current;
        }
        if (advances.findInFlight(session.id()).isPresent()) {
            throw new SimulatorAdvanceInFlightException(session.id());
        }

        String advanceId = Ids.generate("simadv_");
        String idempotencyKey = session.id() + ":" + tradeDate;
        Map<String, Object> simDaySpec = buildSimDaySpec(session, advanceId, tradeDate, idempotencyKey);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        SimulatorDayAdvanceRecord queued = new SimulatorDayAdvanceRecord(
                advanceId, session.id(), tradeDate, "QUEUED", idempotencyKey, simDaySpec,
                null, null, null, null, session.portfolioStateVersion(), null, now, null);
        return advances.insert(queued);
    }

    /** Gateway I/O is deliberately outside a transaction; the queued row is already durable. */
    public SimulatorAdvanceResponse submitPreparedAdvance(String advanceId) {
        SimulatorDayAdvanceRecord advance = advances.findById(advanceId)
                .orElseThrow(() -> new SimulatorNotFoundException(advanceId));
        if (!"QUEUED".equalsIgnoreCase(advance.status())) {
            return SimulatorAdvanceResponse.from(advance);
        }
        return submitToGateway(advance.id(), advance.request(), advance.idempotencyKey());
    }

    /** 计算从会话下一交易日开始的至多 maxDays 个工作日（受 {@link #MAX_CATCH_UP_DAYS} 上限约束）。 */
    public List<LocalDate> plannedCatchUpDates(SimulatorSessionRecord session, int maxDays) {
        int limit = Math.min(Math.max(maxDays, 0), MAX_CATCH_UP_DAYS);
        if (limit == 0) {
            return List.of();
        }
        LocalDate next;
        try {
            next = resolveTradeDate(session, null);
        } catch (SimulatorValidationException exception) {
            return List.of();
        }
        LocalDate latest = latestAllowedTradeDate(session);
        List<LocalDate> dates = new ArrayList<>();
        for (LocalDate date = next; !date.isAfter(latest) && dates.size() < limit; date = date.plusDays(1)) {
            if (SimulatorSessionService.isWeekday(date)) {
                dates.add(date);
            }
        }
        return List.copyOf(dates);
    }

    /** 同步 catch-up：逐日推进并等待终态，直到完成、失败、达到上限或会话不再 RUNNING。 */
    public SimulatorCatchUpResponse catchUp(String ownerId, String sessionId, Integer maxDays) {
        int limit = maxDays == null ? MAX_CATCH_UP_DAYS : Math.min(Math.max(maxDays, 1), MAX_CATCH_UP_DAYS);
        SimulatorSessionRecord session = sessions.findByIdForOwner(sessionId, ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));
        if (!"RUNNING".equals(session.status())) {
            throw new SimulatorValidationException("仅 RUNNING 会话可 catch-up");
        }
        if (waiter == null) {
            throw new SimulatorValidationException("日推进等待器未配置");
        }
        List<SimulatorAdvanceResponse> completed = new ArrayList<>();
        String stopReason = "COMPLETED";
        for (int i = 0; i < limit; i++) {
            session = sessions.findById(sessionId).orElseThrow(() -> new SimulatorNotFoundException(sessionId));
            if (!"RUNNING".equals(session.status())) {
                stopReason = "SESSION_" + session.status();
                break;
            }
            LocalDate next;
            try {
                next = resolveTradeDate(session, null);
            } catch (SimulatorValidationException exception) {
                stopReason = "NO_NEXT_TRADE_DATE";
                break;
            }
            LocalDate latestAllowed = latestAllowedTradeDate(session);
            if (next.isAfter(latestAllowed)) {
                stopReason = "CAUGHT_UP";
                break;
            }
            SimulatorAdvanceResponse submitted = requestAdvance(ownerId, sessionId,
                    new CreateSimulatorAdvanceRequest(next));
            SimulatorDayAdvanceRecord terminal = waiter.awaitTerminal(submitted.id(), Duration.ofSeconds(90));
            SimulatorAdvanceResponse response = SimulatorAdvanceResponse.from(terminal);
            completed.add(response);
            if (!"SUCCEEDED".equalsIgnoreCase(terminal.status())) {
                stopReason = terminal.errorCode() == null ? "ADVANCE_FAILED" : terminal.errorCode();
                notify(session.ownerId(), "SIMULATOR_ADVANCE_FAILED", Map.of(
                        "sessionId", sessionId,
                        "advanceId", terminal.id(),
                        "tradeDate", String.valueOf(terminal.tradeDate()),
                        "errorCode", String.valueOf(terminal.errorCode())));
                break;
            }
        }
        if ("COMPLETED".equals(stopReason) && completed.size() >= limit) {
            stopReason = "MAX_DAYS_REACHED";
        }
        notify(ownerId, "SIMULATOR_CATCH_UP_FINISHED", Map.of(
                "sessionId", sessionId,
                "completedDays", completed.size(),
                "stopReason", stopReason));
        return new SimulatorCatchUpResponse(sessionId, limit, completed.size(), stopReason, List.copyOf(completed));
    }

    /** 查询推进详情（先校验会话归属当前用户）。 */
    public SimulatorAdvanceResponse getAdvance(String ownerId, String sessionId, String advanceId) {
        sessions.findByIdForOwner(sessionId, ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));
        return SimulatorAdvanceResponse.from(advances.findByIdForSession(sessionId, advanceId)
                .orElseThrow(() -> new SimulatorNotFoundException(advanceId)));
    }

    // 显式指定交易日时校验区间（须晚于 asofDate 且不早于 startDate）；未指定时取 asofDate 的下一工作日
    private LocalDate resolveTradeDate(SimulatorSessionRecord session, LocalDate requested) {
        if (requested != null) {
            if (session.asofDate() != null && !requested.isAfter(session.asofDate())) {
                throw new SimulatorValidationException("tradeDate 必须晚于 asofDate");
            }
            if (requested.isBefore(session.startDate())) {
                throw new SimulatorValidationException("tradeDate 不能早于 startDate");
            }
            return requested;
        }
        if (session.asofDate() == null) {
            return session.startDate();
        }
        LocalDate next = SimulatorSessionService.nextWeekday(session.asofDate());
        if (next == null) {
            throw new SimulatorValidationException("无法解析下一交易日");
        }
        return next;
    }

    // 允许推进的最晚交易日：优先 live catalog，其次会话快照，最后回退到昨天并受 coverageEnd 约束
    private LocalDate latestAllowedTradeDate(SimulatorSessionRecord session) {
        LocalDate latest = resolveLiveLatestComplete(session);
        if (latest != null) {
            return latest;
        }
        // 无 catalog 时回退：会话快照 / coverage / 日历上一完整工作日
        latest = datasetDate(session.dataset(), "latestCompleteTradingDate");
        if (latest != null) {
            return latest;
        }
        latest = LocalDate.now(clock).minusDays(1);
        while (!SimulatorSessionService.isWeekday(latest)) {
            latest = latest.minusDays(1);
        }
        LocalDate coverageEnd = coverageEnd(session.dataset());
        if (coverageEnd != null && coverageEnd.isBefore(latest)) {
            latest = coverageEnd;
        }
        return latest;
    }

    /**
     * 本次推进实际使用的数据集版本。
     *
     * <p>会话创建时冻结的是「数据集 id + 版本」，但数据集版本不可变（版本号即
     * {@code latestCompleteTradingDate}），数据更新只会发布<b>新版本</b>。若一直用
     * 冻结版本，上限永远停在建会话那一天，会话建成即注定推不动。</p>
     *
     * <p>因此推进时取「同一 dataset id 下最新的就绪版本」：同一数据集族的后续版本
     * 覆盖范围只增不减、复权口径一致，取新版本不会让历史行情口径漂移。这与回测
     * 冻结版本不同——回测要可复现，必须钉死；虚拟实盘是持续向前演进的活会话，
     * 它的意义就是用最新行情继续跑。</p>
     *
     * <p>找不到更新版本时回退到会话冻结的版本，保证行为退化而不是失败。</p>
     */
    private Map<String, Object> effectiveDataset(SimulatorSessionRecord session) {
        Map<String, Object> pinned = session.dataset();
        if (catalog == null || pinned == null) {
            return pinned;
        }
        Object id = pinned.get("id");
        if (id == null) {
            return pinned;
        }
        return catalog.findLatestReadyDataset(String.valueOf(id))
                .map(record -> datasetPayload(pinned, record))
                .orElse(pinned);
    }

    /**
     * 用新版本的行情边界与 manifest 覆盖会话冻结的 dataset 载荷。
     *
     * <p>只替换「版本相关」的部分：id 保持不变，version / manifest / manifestHash /
     * coverage / latestCompleteTradingDate 全部取自新版本。Worker 侧按 manifest 里的
     * {@code executionMappings} 解析 ClickHouse 视图，因此 manifest 必须整体换，
     * 只改版本号会让 Worker 读到旧版本的行情。</p>
     */
    private Map<String, Object> datasetPayload(Map<String, Object> pinned, DatasetVersionRecord record) {
        Map<String, Object> payload = new LinkedHashMap<>(pinned);
        payload.put("version", record.version());
        // Worker 只接受 v2「安全执行投影」：完整 Manifest 里的 DDL / 行数 / 结构目录
        // 属于内部信息，QWeSDK 会直接拒收（DATASET_MANIFEST_INVALID）。目录里存的是
        // 完整 Manifest，这里必须先投影，与回测/因子研究走同一条路。
        payload.put("manifest", ExecutionManifestProjection.forExecution(
                record.manifestJson(), record.manifestHash(), MANIFEST_MAPPER));
        payload.put("sourceType", "clickhouse");
        payload.put("manifestHash", record.manifestHash());
        payload.put("coverageStart", record.coverageStart() == null ? null : record.coverageStart().toString());
        payload.put("coverageEnd", record.coverageEnd() == null ? null : record.coverageEnd().toString());
        LocalDate latest = record.latestCompleteTradingDate() != null
                ? record.latestCompleteTradingDate()
                : record.coverageEnd();
        payload.put("latestCompleteTradingDate", latest == null ? null : latest.toString());
        payload.put("sourceRef", "dataset://" + record.id() + "/" + record.version());
        return payload;
    }

    // 从数据集目录查询该数据集版本的最新完整交易日；catalog 缺失或数据未就绪时返回 null 触发回退
    private LocalDate resolveLiveLatestComplete(SimulatorSessionRecord session) {
        if (catalog == null || session.dataset() == null) {
            return null;
        }
        Object id = session.dataset().get("id");
        Object version = session.dataset().get("version");
        if (id == null || version == null) {
            return null;
        }
        // 上限取「同一数据集 id 下最新就绪版本」的最新完整交易日，与 effectiveDataset 一致；
        // 否则会出现「用新版本跑、却按旧版本判上限」的错配。
        return catalog.findLatestReadyDataset(String.valueOf(id))
                .map(record -> {
                    if (record.latestCompleteTradingDate() != null) {
                        return record.latestCompleteTradingDate();
                    }
                    return record.coverageEnd();
                })
                .orElseGet(() -> catalog.findDatasetVersion(String.valueOf(id), String.valueOf(version))
                        .map(record -> {
                            if (record.latestCompleteTradingDate() != null) {
                                return record.latestCompleteTradingDate();
                            }
                            return record.coverageEnd();
                        })
                        .orElse(null));
    }

    private static LocalDate datasetDate(Map<String, Object> dataset, String key) {
        if (dataset == null || dataset.get(key) == null) {
            return null;
        }
        return LocalDate.parse(String.valueOf(dataset.get(key)));
    }

    private LocalDate coverageEnd(Map<String, Object> dataset) {
        if (dataset == null) {
            return null;
        }
        Object direct = dataset.get("coverageEnd");
        if (direct != null) {
            return LocalDate.parse(String.valueOf(direct));
        }
        Object coverage = dataset.get("coverage");
        if (coverage instanceof Map<?, ?> map && map.get("end") != null) {
            return LocalDate.parse(String.valueOf(map.get("end")));
        }
        Object manifest = dataset.get("manifest");
        if (manifest instanceof Map<?, ?> manifestMap) {
            Object nested = manifestMap.get("coverage");
            if (nested instanceof Map<?, ?> coverageMap && coverageMap.get("end") != null) {
                return LocalDate.parse(String.valueOf(coverageMap.get("end")));
            }
        }
        return null;
    }

    /**
     * 构造提交给 Gateway 的 SimDaySpec。
     *
     * <p>{@code warmupDays=60} 为策略预热窗口；{@code expectedPortfolioStateVersion} 供 Gateway 侧
     * 感知版本，最终一致性仍由回调落账时的乐观锁保证。</p>
     */
    private Map<String, Object> buildSimDaySpec(SimulatorSessionRecord session, String advanceId,
                                                LocalDate tradeDate, String idempotencyKey) {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("schemaVersion", "1.0");
        spec.put("advanceId", advanceId);
        spec.put("sessionId", session.id());
        spec.put("tradeDate", tradeDate.toString());
        spec.put("strategyCode", session.strategyCode());
        spec.put("strategyEntryPoint", session.entryPoint());
        spec.put("dataset", effectiveDataset(session));
        spec.put("symbols", session.symbols());
        spec.put("parameters", Map.of());
        spec.put("dataExtraction", Map.of());
        spec.put("costModel", session.costModel());
        spec.put("riskRuleSet", session.riskRuleSet());
        spec.put("portfolioState", session.portfolioState());
        spec.put("expectedPortfolioStateVersion", session.portfolioStateVersion());
        spec.put("warmupDays", 60);
        spec.put("idempotencyKey", idempotencyKey);
        return spec;
    }

    /**
     * 受理 Gateway 回调的推进结果（幂等）。
     *
     * <p>流程：校验载荷 → 已成功则直接返回 duplicate → 失败则标记并通知 → 成功则以乐观锁更新
     * 组合状态、写入成交/持仓/净值/风险事件，最后标记 SUCCEEDED 并通知。</p>
     */
    @Transactional
    public SimulatorAdvanceAcceptance accept(String advanceId, SimulatorAdvanceResult result) {
        validate(advanceId, result);
        SimulatorDayAdvanceRecord advance = advances.findById(advanceId)
                .orElseThrow(() -> new SimulatorNotFoundException(advanceId));
        if ("SUCCEEDED".equalsIgnoreCase(advance.status()) || advances.alreadySucceeded(advanceId)) {
            return new SimulatorAdvanceAcceptance(advanceId, true);
        }
        SimulatorSessionRecord session = sessions.findById(advance.sessionId())
                .orElseThrow(() -> new SimulatorNotFoundException(advance.sessionId()));
        if (!session.id().equals(result.sessionId())) {
            throw new SimulatorValidationException("回调 sessionId 与推进记录不一致");
        }

        Map<String, Object> summary = resultSummary(result);
        if (!"succeeded".equalsIgnoreCase(result.status())) {
            String failureCode = result.errorCode() == null ? "SIM_DAY_ADVANCE_FAILED" : result.errorCode();
            advances.markFailed(advanceId, failureCode, summary);
            if (catchUpJobs != null) {
                // 该日无行情（法定节假日）不算失败：跳过该日继续推进下一天，
                // 否则一次节假日就会让整个 catch-up 任务挂掉。
                if ("DATASET_NOT_READY".equals(failureCode)) {
                    catchUpJobs.skipAdvance(advanceId);
                } else {
                    catchUpJobs.failAdvance(advanceId, failureCode);
                }
            }
            notify(session.ownerId(), "SIMULATOR_ADVANCE_FAILED", Map.of(
                    "sessionId", session.id(),
                    "advanceId", advanceId,
                    "tradeDate", String.valueOf(result.tradeDate()),
                    "errorCode", String.valueOf(result.errorCode())));
            return new SimulatorAdvanceAcceptance(advanceId, false);
        }

        long expected = result.expectedPortfolioStateVersion();
        if (expected != session.portfolioStateVersion()) {
            throw new SimulatorStateConflictException(advanceId);
        }
        long nextVersion = expected + 1;
        boolean updated = sessions.updatePortfolioState(
                session.id(), expected, result.portfolioState(), result.tradeDate(), nextVersion);
        if (!updated) {
            throw new SimulatorStateConflictException(advanceId);
        }

        List<SimulatorLedgerRepository.SimulatorTradeWrite> trades = parseTrades(result);
        ledger.insertTrades(session.id(), advanceId, result.tradeDate(), trades);
        List<SimulatorLedgerRepository.SimulatorPositionWrite> positionSnapshots =
                parsePositions(result.portfolioState(), result.positionSnapshots());
        ledger.upsertPositionSnapshots(session.id(), result.tradeDate(), positionSnapshots);
        EquityPoint equity = equityFromState(result.portfolioState(), positionSnapshots);
        summary.put("valuationComplete", equity != null);
        if (equity != null) {
            BigDecimal previousValue = ledger.findPreviousEquityTotalValue(session.id(), result.tradeDate())
                    .orElse(session.initialCapital());
            BigDecimal dailyReturn = previousValue.signum() == 0
                    ? null : equity.totalValue().divide(previousValue, 10, java.math.RoundingMode.HALF_UP)
                    .subtract(BigDecimal.ONE);
            ledger.upsertEquityPoint(session.id(), result.tradeDate(), equity.cash(), equity.positionValue(),
                    equity.totalValue(), dailyReturn);
        }
        if (result.warnings() != null && !result.warnings().isEmpty()) {
            ledger.insertRiskEvents(session.id(), advanceId, result.warnings());
        }
        if (equity != null) {
            applyRisk(session, advanceId, result.portfolioState(), equity.totalValue());
        }
        advances.markSucceeded(advanceId, nextVersion, summary);
        if (catchUpJobs != null) {
            String finalSessionStatus = sessions.findById(session.id())
                    .map(SimulatorSessionRecord::status).orElse("STOPPED");
            catchUpJobs.completeAdvance(advanceId, finalSessionStatus);
        }
        Map<String, Object> notification = new LinkedHashMap<>();
        notification.put("sessionId", session.id());
        notification.put("advanceId", advanceId);
        notification.put("tradeDate", String.valueOf(result.tradeDate()));
        notification.put("valuationComplete", equity != null);
        if (equity != null) {
            notification.put("totalValue", equity.totalValue().toPlainString());
        }
        notify(session.ownerId(), "SIMULATOR_ADVANCE_SUCCEEDED", notification);
        return new SimulatorAdvanceAcceptance(advanceId, false);
    }

    /** 评估风险规则并写入风险事件；命中需暂停的规则时把 RUNNING 会话转为 PAUSED。 */
    private void applyRisk(SimulatorSessionRecord session, String advanceId,
                           Map<String, Object> portfolioState, BigDecimal totalValue) {
        List<SimulatorRiskEvaluator.RiskFinding> findings =
                riskEvaluator.evaluate(session, portfolioState, totalValue);
        if (findings.isEmpty()) {
            return;
        }
        List<Map<String, Object>> events = new ArrayList<>();
        boolean pause = false;
        for (SimulatorRiskEvaluator.RiskFinding finding : findings) {
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("code", finding.code());
            event.put("message", finding.message());
            event.put("severity", finding.severity());
            events.add(event);
            pause = pause || finding.pauseSession();
            notify(session.ownerId(), "SIMULATOR_RISK_" + finding.code(), Map.of(
                    "sessionId", session.id(),
                    "advanceId", advanceId,
                    "message", finding.message(),
                    "severity", finding.severity()));
        }
        ledger.insertRiskEvents(session.id(), advanceId, events);
        if (pause && "RUNNING".equals(session.status())) {
            sessions.updateStatus(session.id(), session.ownerId(), "RUNNING", "PAUSED");
        }
    }

    /** 发布通知；通知失败被吞掉，不影响推进结果。 */
    private void notify(String userId, String eventType, Map<String, Object> payload) {
        if (notifications == null || userId == null || userId.isBlank()) {
            return;
        }
        try {
            notifications.publish(userId, eventType, payload);
        } catch (RuntimeException ignored) {
            // 通知失败不回滚推进结果
        }
    }

    /** 校验回调载荷的基本字段与 schemaVersion（仅做形式校验，不校验业务状态）。 */
    private void validate(String advanceId, SimulatorAdvanceResult result) {
        if (result == null) {
            throw new SimulatorValidationException("SimAdvanceResult 不能为空");
        }
        if (!"1.0".equals(result.schemaVersion())) {
            throw new SimulatorValidationException("不支持的 SimAdvanceResult schemaVersion");
        }
        if (result.advanceId() == null || !result.advanceId().equals(advanceId)) {
            throw new SimulatorValidationException("advanceId 不匹配");
        }
        if (result.sessionId() == null || result.sessionId().isBlank()) {
            throw new SimulatorValidationException("缺少 sessionId");
        }
        if (result.tradeDate() == null) {
            throw new SimulatorValidationException("缺少 tradeDate");
        }
        if (result.status() == null || result.status().isBlank()) {
            throw new SimulatorValidationException("缺少 status");
        }
        if ("succeeded".equalsIgnoreCase(result.status()) && result.portfolioState() == null) {
            throw new SimulatorValidationException("成功结果缺少 portfolioState");
        }
    }

    private Map<String, Object> resultSummary(SimulatorAdvanceResult result) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("status", result.status());
        summary.put("errorCode", result.errorCode());
        summary.put("tradeDate", result.tradeDate() == null ? null : result.tradeDate().toString());
        summary.put("dayTradeCount", result.dayTrades() == null ? 0 : result.dayTrades().size());
        summary.put("celeryTaskId", result.celeryTaskId());
        return summary;
    }

    private List<SimulatorLedgerRepository.SimulatorTradeWrite> parseTrades(SimulatorAdvanceResult result) {
        List<SimulatorLedgerRepository.SimulatorTradeWrite> output = new ArrayList<>();
        if (result.dayTrades() == null) {
            return output;
        }
        int index = 0;
        for (Map<String, Object> raw : result.dayTrades()) {
            if (raw == null) {
                continue;
            }
            String symbol = text(raw, "symbol");
            String side = text(raw, "side");
            BigDecimal quantity = decimal(raw, "quantity");
            BigDecimal price = decimal(raw, "price");
            if (symbol == null || side == null || quantity == null || price == null) {
                continue;
            }
            String id = "simtr_" + result.advanceId() + "_" + index++;
            OffsetDateTime executedAt = offsetDateTime(raw.get("executedAt"));
            output.add(new SimulatorLedgerRepository.SimulatorTradeWrite(
                    id, result.tradeDate(), symbol, side, quantity, price,
                    decimal(raw, "commission"), decimal(raw, "tax"), decimal(raw, "transferFee"),
                    executedAt, raw));
        }
        return output;
    }

    private List<SimulatorLedgerRepository.SimulatorPositionWrite> parsePositions(
            Map<String, Object> state, List<Map<String, Object>> rawSnapshots) {
        List<SimulatorLedgerRepository.SimulatorPositionWrite> output = new ArrayList<>();
        if (state == null) {
            return output;
        }
        Map<String, Map<String, Object>> snapshots = new LinkedHashMap<>();
        if (rawSnapshots != null) {
            for (Map<String, Object> snapshot : rawSnapshots) {
                if (snapshot != null && snapshot.get("symbol") != null) {
                    snapshots.put(String.valueOf(snapshot.get("symbol")), snapshot);
                }
            }
        }
        Object rawPositions = state.get("positions");
        if (!(rawPositions instanceof Map<?, ?> positions)) {
            return output;
        }
        for (Map.Entry<?, ?> entry : positions.entrySet()) {
            if (!(entry.getValue() instanceof Map<?, ?> info)) {
                continue;
            }
            String symbol = String.valueOf(entry.getKey());
            BigDecimal quantity = decimalValue(info.get("volume"));
            BigDecimal avgCost = decimalValue(info.containsKey("avgPrice") ? info.get("avgPrice") : info.get("avg_price"));
            if (quantity == null || avgCost == null) {
                continue;
            }
            Map<String, Object> snapshot = snapshots.get(symbol);
            BigDecimal marketPrice = null;
            BigDecimal marketValue = null;
            if (snapshot != null) {
                BigDecimal snapshotQuantity = decimalValue(snapshot.get("quantity"));
                if (snapshotQuantity != null && snapshotQuantity.compareTo(quantity) == 0) {
                    marketPrice = decimalValue(snapshot.get("marketPrice"));
                    marketValue = decimalValue(snapshot.get("marketValue"));
                }
            }
            if (snapshot == null) {
                marketPrice = decimalValue(info.containsKey("marketPrice") ? info.get("marketPrice") : info.get("market_price"));
                marketValue = decimalValue(info.containsKey("marketValue") ? info.get("marketValue") : info.get("market_value"));
            }
            output.add(new SimulatorLedgerRepository.SimulatorPositionWrite(
                    symbol, quantity, avgCost, marketPrice, marketValue));
        }
        return output;
    }

    private EquityPoint equityFromState(Map<String, Object> state,
                                        List<SimulatorLedgerRepository.SimulatorPositionWrite> positions) {
        BigDecimal cash = decimalValue(state == null ? null : state.get("cash"));
        if (cash == null) {
            cash = BigDecimal.ZERO;
        }
        BigDecimal positionValue = BigDecimal.ZERO;
        for (SimulatorLedgerRepository.SimulatorPositionWrite position : positions) {
            if (position.marketPrice() == null || position.marketValue() == null) {
                return null;
            }
            positionValue = positionValue.add(position.marketValue());
        }
        return new EquityPoint(cash, positionValue, cash.add(positionValue));
    }

    private static String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static BigDecimal decimal(Map<String, Object> map, String key) {
        return decimalValue(map.get(key));
    }

    private static BigDecimal decimalValue(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static OffsetDateTime offsetDateTime(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text.replace("Z", "+00:00"));
        } catch (Exception exception) {
            return OffsetDateTime.now(ZoneOffset.UTC);
        }
    }

    private record EquityPoint(BigDecimal cash, BigDecimal positionValue, BigDecimal totalValue) {
    }
}
