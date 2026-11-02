package com.helix.quant.simulator;

import com.helix.quant.backtest.BacktestCatalogRepository;
import com.helix.quant.backtest.BacktestRunRepository;
import com.helix.quant.backtest.BacktestRunSnapshot;
import com.helix.quant.backtest.BacktestRunStatus;
import com.helix.quant.backtest.DatasetVersionRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.helix.quant.system.Ids;

/**
 * 模拟会话的生命周期服务：从成功回测创建会话、启动/暂停/停止，并提供交易日辅助工具。
 *
 * <p>状态机：{@code CREATED → RUNNING ⇄ PAUSED → STOPPED}；启动仅允许 CREATED/PAUSED，暂停仅允许
 * RUNNING，停止为幂等。创建时会话侧行情边界以 live catalog 刷新（策略仍冻结在回测快照）。</p>
 */
@Service
public class SimulatorSessionService {
    /** 当前模拟交易协议版本，创建会话时必须与之匹配。 */
    public static final String AGREEMENT_VERSION = "sim-agreement-v1";
    /** 会话所需的最低 QWeSDK 版本。 */
    public static final String MIN_QWESDK_VERSION = "1.0.14";

    private final SimulatorSessionRepository sessions;
    private final BacktestRunRepository backtests;
    private final BacktestCatalogRepository catalog;
    private final SimulatorCapitalService capital;

    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests) {
        this(sessions, backtests, null, null);
    }

    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests,
                                   BacktestCatalogRepository catalog) {
        this(sessions, backtests, catalog, null);
    }

    @Autowired
    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests,
                                   BacktestCatalogRepository catalog, SimulatorCapitalService capital) {
        this.sessions = sessions;
        this.backtests = backtests;
        this.catalog = catalog;
        this.capital = capital;
    }

    /**
     * 基于当前用户的一条成功回测创建模拟会话。
     *
     * <p>从回测快照提取策略代码/数据集/成本模型/风控规则并冻结；起始交易日默认取回测结束后的
     * 下一工作日，显式指定时不得超过最新完整交易日。会话初始为 CREATED 状态。</p>
     */
    @Transactional
    public SimulatorSessionResponse create(String ownerId, CreateSimulatorSessionRequest request) {
        if (request == null || request.sourceBacktestRunId() == null || request.sourceBacktestRunId().isBlank()) {
            throw new SimulatorValidationException("sourceBacktestRunId 不能为空");
        }
        if (request.agreementVersion() == null || !AGREEMENT_VERSION.equals(request.agreementVersion())) {
            throw new SimulatorValidationException("请确认模拟交易协议版本 " + AGREEMENT_VERSION);
        }
        BacktestRunSnapshot run = backtests.findByIdForOwner(request.sourceBacktestRunId(), ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(request.sourceBacktestRunId()));
        if (run.status() != BacktestRunStatus.SUCCEEDED) {
            throw new SimulatorValidationException("仅成功回测可创建模拟会话");
        }
        Map<String, Object> snapshot = run.requestSnapshot() == null ? Map.of() : run.requestSnapshot();
        String strategyCode = text(snapshot.get("strategyCode"));
        String strategyCodeHash = text(snapshot.get("strategyCodeHash"));
        if (strategyCode == null || strategyCode.isBlank() || strategyCodeHash == null || strategyCodeHash.isBlank()) {
            throw new SimulatorValidationException("回测快照缺少策略代码，无法创建模拟会话");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> dataset = snapshot.get("dataset") instanceof Map<?, ?> raw
                ? copyMap((Map<String, Object>) raw) : null;
        if (dataset == null || dataset.isEmpty()) {
            throw new SimulatorValidationException("回测快照缺少数据集");
        }
        List<String> symbols = stringList(snapshot.get("symbols"));
        // 启动资金优先取请求里的手动金额（从资金账户划拨）；未提供时回退到回测快照的初始资金。
        BigDecimal initialCapital = request.initialCapital() != null
                ? request.initialCapital()
                : decimal(snapshot.get("initialCapital"));
        if (initialCapital == null || initialCapital.signum() <= 0) {
            throw new SimulatorValidationException("启动资金必须大于 0");
        }

        DatasetBounds bounds = resolveDatasetBounds(dataset);
        LocalDate startDate = request.startDate() != null
                ? request.startDate()
                : defaultStartAfterBacktest(snapshot, bounds);
        if (startDate.isBefore(bounds.coverageStart())) {
            throw new SimulatorValidationException(
                    "startDate 不能早于数据集 coverageStart（" + bounds.coverageStart() + "）");
        }
        // 开始日必须落在数据集「最新完整交易日」之内。
        //
        // 以前默认值（「回测结束下一交易日」）会刻意放行，等数据就绪后再推进；但数据集版本是
        // 不可变的（版本号即 latestCompleteTradingDate），会话一旦建成就锁死在该版本上，
        // 数据更新只能发布**新版本**，不会让旧版本的上限前移。于是这类会话建得出来、
        // 却永远推不动：推进时一律拿 startDate 去比该版本的 latestComplete，必然超限。
        //
        // 这里改为创建时直接拦下，并说明该怎么做，避免用户拿到一个注定失败的会话。
        if (startDate.isAfter(bounds.latestComplete())) {
            throw new SimulatorValidationException(
                    "模拟开始日 " + startDate + " 超出数据集版本 " + datasetLabel(dataset)
                            + " 的最新完整交易日 " + bounds.latestComplete()
                            + "。请等待数据发布新版本后重跑回测并重建会话，或改用覆盖该日期的回测。");
        }
        if (!isWeekday(startDate)) {
            throw new SimulatorValidationException("startDate 必须是交易日");
        }

        // 刷新会话侧行情边界（策略仍冻结；coverage/最新完整日取 live catalog）
        dataset.put("coverageStart", bounds.coverageStart().toString());
        dataset.put("coverageEnd", bounds.coverageEnd().toString());
        dataset.put("latestCompleteTradingDate", bounds.latestComplete().toString());

        String entryPoint = text(snapshot.get("strategyEntryPoint"));
        if (entryPoint == null || entryPoint.isBlank()) {
            entryPoint = "qwesdk_callback_v1";
        }
        String qwesdkVersion = MIN_QWESDK_VERSION;
        @SuppressWarnings("unchecked")
        Map<String, Object> costModel = snapshot.get("costModel") instanceof Map<?, ?> raw
                ? copyMap((Map<String, Object>) raw) : Map.of();
        @SuppressWarnings("unchecked")
        Map<String, Object> riskRuleSet = snapshot.get("riskRuleSet") instanceof Map<?, ?> raw
                ? copyMap((Map<String, Object>) raw) : Map.of();

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String sourceStrategyName = text(snapshot.get("strategyName"));
        LocalDate sourceDateRangeStart = dateValue(dateRangeValue(snapshot, "start"));
        LocalDate sourceDateRangeEnd = dateValue(dateRangeValue(snapshot, "end"));
        SimulatorSessionRecord created = new SimulatorSessionRecord(
                Ids.generate("sims_"),
                ownerId,
                run.strategyVersionId(),
                run.runId(),
                "CREATED",
                entryPoint,
                dataset,
                symbols,
                costModel,
                riskRuleSet,
                strategyCode,
                strategyCodeHash,
                initialCapital,
                startDate,
                null,
                initialPortfolioState(initialCapital),
                0L,
                qwesdkVersion,
                AGREEMENT_VERSION,
                now,
                now,
                sourceStrategyName,
                sourceDateRangeStart,
                sourceDateRangeEnd);
        sessions.insert(created);
        // 从资金账户划拨启动资金；余额不足会抛校验异常并回滚整个创建事务
        if (capital != null) {
            capital.allocate(ownerId, created.id(), initialCapital);
        }
        return SimulatorSessionResponse.from(created);
    }

    /** 从 live catalog 解析数据集 coverage 与最新完整交易日，并校验后者位于 coverage 内。 */
    private DatasetBounds resolveDatasetBounds(Map<String, Object> dataset) {
        String datasetId = text(dataset.get("id"));
        String version = text(dataset.get("version"));
        if (datasetId == null || version == null) {
            throw new SimulatorValidationException("回测快照 dataset 缺少 id/version");
        }
        if (catalog == null) {
            throw new SimulatorValidationException("数据集目录未配置，无法解析最新完整交易日");
        }
        DatasetVersionRecord live = catalog.findDatasetVersion(datasetId, version)
                .orElseThrow(() -> new SimulatorValidationException("数据集未就绪或不存在: " + datasetId + "/" + version));
        LocalDate latestComplete = live.latestCompleteTradingDate();
        LocalDate coverageStart = live.coverageStart();
        LocalDate coverageEnd = live.coverageEnd();
        if (coverageStart == null || coverageEnd == null) {
            throw new SimulatorValidationException("数据集 coverage 不完整");
        }
        // 不可变快照登记时常未填 latestComplete：用 coverageEnd 作为有效「最新完整日」
        if (latestComplete == null) {
            latestComplete = coverageEnd;
        }
        if (latestComplete.isBefore(coverageStart) || latestComplete.isAfter(coverageEnd)) {
            throw new SimulatorValidationException("最新完整交易日超出数据集 coverage");
        }
        return new DatasetBounds(coverageStart, coverageEnd, latestComplete);
    }

    /** 默认起始日 = 回测结束后的下一工作日；须不早于数据集 coverageStart。 */
    private LocalDate defaultStartAfterBacktest(Map<String, Object> snapshot, DatasetBounds bounds) {
        LocalDate backtestEnd = dateRangeEnd(snapshot);
        if (backtestEnd == null) {
            throw new SimulatorValidationException("回测快照缺少 dateRange.end，无法确定模拟开始日");
        }
        LocalDate startDate = nextWeekday(backtestEnd);
        if (startDate == null) {
            throw new SimulatorValidationException("无法解析回测结束后的下一交易日");
        }
        if (startDate.isBefore(bounds.coverageStart())) {
            throw new SimulatorValidationException(
                    "回测结束下一交易日早于数据集 coverageStart（" + bounds.coverageStart() + "）");
        }
        return startDate;
    }

    /**
     * 构造会话响应，并带上该数据集**当前最新就绪版本**的最新完整交易日。
     *
     * <p>会话冻结的数据集版本会落后于数据发布（版本不可变，新数据走新版本），而推进时
     * 已经改用最新就绪版本。前端估算「推进到最新」的范围必须用同一个口径，否则预览的
     * 天数会比实际能推的天数少。</p>
     */
    private SimulatorSessionResponse responseWithLatest(SimulatorSessionRecord session) {
        return SimulatorSessionResponse.from(session, latestCompleteOf(session));
    }

    /** 该数据集 id 下最新就绪版本的最新完整交易日；取不到时回退为会话冻结版本的值。 */
    private LocalDate latestCompleteOf(SimulatorSessionRecord session) {
        if (catalog != null && session.dataset() != null) {
            Object id = session.dataset().get("id");
            if (id != null) {
                LocalDate latest = catalog.findLatestReadyDataset(String.valueOf(id))
                        .map(record -> record.latestCompleteTradingDate() != null
                                ? record.latestCompleteTradingDate()
                                : record.coverageEnd())
                        .orElse(null);
                if (latest != null) {
                    return latest;
                }
            }
        }
        return null;
    }

    /** 数据集版本的可读标签，形如 cn-stock-daily@2026-10-29-v3。 */
    private static String datasetLabel(Map<String, Object> dataset) {
        String id = text(dataset.get("id"));
        String version = text(dataset.get("version"));
        if (id == null && version == null) {
            return "未知版本";
        }
        return (id == null ? "?" : id) + "@" + (version == null ? "?" : version);
    }

    private static LocalDate dateRangeEnd(Map<String, Object> snapshot) {
        Object raw = snapshot.get("dateRange");
        if (!(raw instanceof Map<?, ?> range)) {
            return null;
        }
        Object end = range.get("end");
        if (end == null || String.valueOf(end).isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(String.valueOf(end));
        } catch (RuntimeException exception) {
            throw new SimulatorValidationException("回测 dateRange.end 格式无效");
        }
    }

    private static Object dateRangeValue(Map<String, Object> snapshot, String key) {
        Object raw = snapshot.get("dateRange");
        return raw instanceof Map<?, ?> range ? range.get(key) : null;
    }

    private static LocalDate dateValue(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(String.valueOf(value));
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /** 列出当前用户的会话（最多 100 条）。 */
    public SimulatorSessionList list(String ownerId) {
        return new SimulatorSessionList(sessions.listByOwner(ownerId, 100).stream()
                .map(this::responseWithLatest).toList());
    }

    /** 查询会话详情（校验归属当前用户）。 */
    public SimulatorSessionResponse get(String ownerId, String sessionId) {
        return responseWithLatest(requireOwned(ownerId, sessionId));
    }

    /** 启动会话（CREATED/PAUSED → RUNNING），已是 RUNNING 时幂等返回。 */
    @Transactional
    public SimulatorSessionResponse start(String ownerId, String sessionId) {
        SimulatorSessionRecord session = requireOwned(ownerId, sessionId);
        if ("RUNNING".equals(session.status())) {
            return responseWithLatest(session);
        }
        if (!"CREATED".equals(session.status()) && !"PAUSED".equals(session.status())) {
            throw new SimulatorValidationException("当前状态不可启动: " + session.status());
        }
        if (!sessions.updateStatus(sessionId, ownerId, session.status(), "RUNNING")) {
            throw new SimulatorStateConflictException(sessionId);
        }
        return responseWithLatest(requireOwned(ownerId, sessionId));
    }

    /** 暂停会话（RUNNING → PAUSED），已是 PAUSED 时幂等返回。 */
    @Transactional
    public SimulatorSessionResponse pause(String ownerId, String sessionId) {
        SimulatorSessionRecord session = requireOwned(ownerId, sessionId);
        if ("PAUSED".equals(session.status())) {
            return responseWithLatest(session);
        }
        if (!"RUNNING".equals(session.status())) {
            throw new SimulatorValidationException("仅 RUNNING 会话可暂停");
        }
        if (!sessions.updateStatus(sessionId, ownerId, "RUNNING", "PAUSED")) {
            throw new SimulatorStateConflictException(sessionId);
        }
        return responseWithLatest(requireOwned(ownerId, sessionId));
    }

    /** 停止会话（→ STOPPED），幂等；{@code liquidate=true} 暂不支持。 */
    @Transactional
    public SimulatorSessionResponse stop(String ownerId, String sessionId, boolean liquidate) {
        if (liquidate) {
            throw new SimulatorValidationException("M3 暂不支持 liquidate=true，请先推进后再停止");
        }
        SimulatorSessionRecord session = requireOwned(ownerId, sessionId);
        if ("STOPPED".equals(session.status())) {
            return responseWithLatest(session);
        }
        // 必须带 fromStatus 做条件更新：无状态谓词的 UPDATE 在并发下两个请求都会成功，
        // 于是各自结算一次，资金账户被加回两次（现金 0、净值 1200 万的会话会变成 2400 万）。
        if (!sessions.updateStatus(sessionId, ownerId, session.status(), "STOPPED")) {
            throw new SimulatorStateConflictException(sessionId);
        }
        // 结算：按当前总市值归还资金账户（尚未推进过时回退到启动资金），并记入流水
        if (capital != null) {
            capital.settleFromLatest(ownerId, sessionId, session.initialCapital());
        }
        return responseWithLatest(requireOwned(ownerId, sessionId));
    }

    /**
     * 删除会话及其历史数据。
     *
     * <p>未停止的会话先按当前市值停止并结算，把资金回收进资金池，再移除会话本体——「删除」不会
     * 悄悄吞掉仍在占用的资金。已经真实发生过的划拨/结算流水保留用于对账。有进行中的推进或追赶
     * 任务时拒绝，避免回调写回已删除的会话。</p>
     */
    @Transactional
    public void delete(String ownerId, String sessionId) {
        SimulatorSessionRecord session = requireOwned(ownerId, sessionId);
        if (sessions.hasInFlightWork(sessionId)) {
            throw new SimulatorValidationException("会话有正在进行的推进或追赶任务，请等待其结束后再删除");
        }
        if (!"STOPPED".equals(session.status())) {
            stop(ownerId, sessionId, false);
        }
        if (!sessions.deleteByIdForOwner(sessionId, ownerId)) {
            throw new SimulatorNotFoundException(sessionId);
        }
    }

    /** 校验会话归属当前用户，否则抛 {@link SimulatorNotFoundException}。 */
    SimulatorSessionRecord requireOwned(String ownerId, String sessionId) {
        return sessions.findByIdForOwner(sessionId, ownerId)
                .orElseThrow(() -> new SimulatorNotFoundException(sessionId));
    }

    /** 构造会话初始组合状态（全额现金、空持仓、订单号从 1 起、asofDate 为空）。 */
    static Map<String, Object> initialPortfolioState(BigDecimal capital) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("schemaVersion", "1.0");
        state.put("cash", capital.toPlainString());
        state.put("positions", Map.of());
        state.put("nextOrderId", 1);
        state.put("strategyContext", Map.of());
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("asofDate", null);
        meta.put("capitalBase", capital.toPlainString());
        state.put("meta", meta);
        return state;
    }

    /** 返回严格晚于给定日期的下一个工作日（仅跳过周末，不含法定节假日）。 */
    static LocalDate nextWeekday(LocalDate day) {
        LocalDate cursor = day == null ? null : day.plusDays(1);
        while (cursor != null && !isWeekday(cursor)) {
            cursor = cursor.plusDays(1);
        }
        return cursor;
    }

    /** 是否为工作日（周一至周五；不判断法定节假日）。 */
    static boolean isWeekday(LocalDate day) {
        if (day == null) {
            return false;
        }
        DayOfWeek dow = day.getDayOfWeek();
        return dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY;
    }

    private record DatasetBounds(LocalDate coverageStart, LocalDate coverageEnd, LocalDate latestComplete) {
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Map<String, Object> copyMap(Map<String, Object> source) {
        return new LinkedHashMap<>(source);
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> output = new ArrayList<>();
        for (Object item : list) {
            if (item != null) {
                output.add(String.valueOf(item));
            }
        }
        return List.copyOf(output);
    }
}
