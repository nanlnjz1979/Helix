package com.helix.quant.simulator;

import com.helix.quant.backtest.BacktestCatalogRepository;
import com.helix.quant.backtest.BacktestResult;
import com.helix.quant.backtest.BacktestResultRepository;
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
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.helix.quant.system.Ids;
import com.helix.quant.capability.ExecutionCapabilities;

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
    private final BacktestResultRepository results;
    private final BacktestCatalogRepository catalog;
    private final SimulatorCapitalService capital;
    private final SimulatorTradingDatePlanner planner;

    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests) {
        this(sessions, backtests, null, null, null, null);
    }

    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests,
                                   BacktestCatalogRepository catalog) {
        this(sessions, backtests, catalog, null, null, null);
    }

    /** 兼容构造：旧调用方不传交易日历规划器，等价于 planner=null（退回工作日逻辑）。 */
    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests,
                                   BacktestCatalogRepository catalog, SimulatorCapitalService capital) {
        this(sessions, backtests, catalog, capital, null, null);
    }

    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests,
                                   BacktestCatalogRepository catalog, SimulatorCapitalService capital,
                                   SimulatorTradingDatePlanner planner) {
        this(sessions, backtests, catalog, capital, planner, null);
    }

    /**
     * 生产构造：Spring 注入交易日历规划器，会话创建、默认起始日与下一交易日都必须
     * 依据已发布的真实开市日；planner 非 null 时不再使用 nextWeekday() 兜底。
     * 测试可传入内存日历实现，无需访问 stockdata。
     */
    @Autowired
    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests,
                                   BacktestCatalogRepository catalog, SimulatorCapitalService capital,
                                   SimulatorTradingDatePlanner planner, BacktestResultRepository results) {
        this.sessions = sessions;
        this.backtests = backtests;
        this.results = results;
        this.catalog = catalog;
        this.capital = capital;
        this.planner = planner;
    }

    /**
     * 基于当前用户的一条成功回测创建模拟会话。
     *
     * <p>从回测快照提取策略代码/数据集/成本模型/风控规则并冻结；起始交易日默认取回测结束后的
     * 下一工作日。行情尚未发布到起始日时也允许先创建，会话初始为 CREATED，推进时再按当前
     * 最新就绪版本判断是否有可执行交易日。</p>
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
        List<String> symbols = frozenResolvedSymbols(run);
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
        // 显式起始日必须是交易日历中的开市日；未提供日历（如测试构造）时跳过该强校验。
        if (planner != null && request.startDate() != null) {
            try {
                planner.validateStartDate(request.startDate());
            } catch (SimulatorNonTradingDayException exception) {
                throw new SimulatorValidationException(exception.getMessage());
            }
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
        @SuppressWarnings("unchecked")
        Map<String, Object> parameters = snapshot.get("parameters") instanceof Map<?, ?> raw
                ? copyMap((Map<String, Object>) raw) : Map.of();
        @SuppressWarnings("unchecked")
        Map<String, Object> dataExtraction = snapshot.get("dataExtraction") instanceof Map<?, ?> raw
                ? copyMap((Map<String, Object>) raw) : Map.of();

        @SuppressWarnings("unchecked")
        Map<String, Object> frozenCapabilities =
                snapshot.get("executionCapabilities") instanceof Map<?, ?> raw
                        ? copyMap((Map<String, Object>) raw) : null;
        @SuppressWarnings("unchecked")
        Map<String, Object> legacySchema = snapshot.get("parameterSchema") instanceof Map<?, ?> raw
                ? copyMap((Map<String, Object>) raw) : parameters;
        Map<String, Object> capabilities = ExecutionCapabilities.normalize(
                frozenCapabilities, legacySchema, strategyCode, entryPoint);
        ExecutionCapabilities.Eligibility eligibility = ExecutionCapabilities.eligibility(capabilities);
        if (!eligibility.supported()) {
            throw new SimulatorValidationException(eligibilityMessage(eligibility));
        }
        List<Map<String, Object>> declarations =
                SimulatorParityContract.capabilitiesDeclarations(capabilities);
        int requiredIndicatorDays = ExecutionCapabilities.requiredIndicatorDays(capabilities);
        int auxiliaryWarmupDays = ExecutionCapabilities.auxiliaryWarmupDays(capabilities);
        Integer beforeStartDays = positiveInteger(parameters.get("beforeStartDays"));
        if (beforeStartDays == null) {
            throw new SimulatorValidationException("回测参数 beforeStartDays 缺失或无效");
        }
        LocalDate sourceStart = dateValue(dateRangeValue(snapshot, "start"));
        if (sourceStart == null) {
            throw new SimulatorValidationException("回测快照缺少 dateRange.start，无法冻结行情预热锚点");
        }
        LocalDate priceWarmupStartDate = sourceStart.minusDays(beforeStartDays);
        if (priceWarmupStartDate.isBefore(bounds.coverageStart())) {
            priceWarmupStartDate = bounds.coverageStart();
        }
        String frozenSourceVersion = text(dataset.get("version"));
        String frozenManifestHash = text(dataset.get("manifestHash"));
        if (frozenSourceVersion == null || frozenSourceVersion.isBlank()
                || frozenManifestHash == null || frozenManifestHash.isBlank()) {
            throw new SimulatorValidationException("回测快照数据集缺少冻结版本身份");
        }
        dataset.put("frozenSourceVersion", frozenSourceVersion);
        dataset.put("frozenManifestHash", frozenManifestHash);
        String benchmark = text(snapshot.get("benchmark"));
        String executionAdjustmentMode = text(snapshot.get("executionAdjustmentMode"));
        Map<String, Object> frozenInputs = new LinkedHashMap<>();
        frozenInputs.put("frozenParameters", Map.copyOf(parameters));
        frozenInputs.put("frozenSymbols", symbols);
        frozenInputs.put("priceWarmupStartDate", priceWarmupStartDate.toString());
        frozenInputs.put("benchmark", benchmark);
        frozenInputs.put("executionAdjustmentMode", executionAdjustmentMode);
        frozenInputs.put("datasetFingerprint", SimulatorParityContract.datasetFingerprint(dataset));
        frozenInputs.put("auxiliaryFingerprint", SimulatorParityContract.auxiliaryFingerprint(dataset));
        Map<String, Object> strategyContext = SimulatorParityContract.initialStrategyContext(
                declarations, requiredIndicatorDays, auxiliaryWarmupDays, frozenInputs,
                eligibility.stateOwnership());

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
                initialPortfolioState(initialCapital, strategyContext),
                0L,
                qwesdkVersion,
                AGREEMENT_VERSION,
                now,
                now,
                sourceStrategyName,
                sourceDateRangeStart,
                sourceDateRangeEnd,
                parameters,
                dataExtraction,
                benchmark,
                executionAdjustmentMode);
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
        LocalDate startDate;
        if (planner != null) {
            startDate = planner.defaultStartAfterBacktest(backtestEnd);
        } else {
            startDate = nextWeekday(backtestEnd);
        }
        if (startDate == null || bounds.coverageStart().isAfter(startDate)) {
            throw new SimulatorValidationException("无法解析回测结束后的下一交易日");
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
        LocalDate latestComplete = latestCompleteOf(session);
        LocalDate nextTradeDate = null;
        String nextTradeDateStatus = null;
        if (planner != null) {
            try {
                SimulatorTradingDatePlanner.NextTradeDateResult result =
                        planner.resolveNextTradeDate(session, latestComplete);
                nextTradeDate = result.nextTradeDate();
                nextTradeDateStatus = result.status();
            } catch (SimulatorTradingCalendarException exception) {
                nextTradeDate = null;
                nextTradeDateStatus = exception.status();
            }
        }
        return SimulatorSessionResponse.from(session, latestComplete, nextTradeDate, nextTradeDateStatus);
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
        return initialPortfolioState(capital, Map.of());
    }

    /** 构造带 v2 策略状态的会话初始组合。 */
    static Map<String, Object> initialPortfolioState(BigDecimal capital, Map<String, Object> strategyContext) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("schemaVersion", "1.0");
        state.put("cash", capital.toPlainString());
        state.put("positions", Map.of());
        state.put("nextOrderId", 1);
        state.put("strategyContext", strategyContext == null ? Map.of() : strategyContext);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("asofDate", null);
        meta.put("capitalBase", capital.toPlainString());
        state.put("meta", meta);
        return state;
    }

    /** 来源回测结果中的有序股票池是模拟器唯一可用的股票池事实来源。 */
    private List<String> frozenResolvedSymbols(BacktestRunSnapshot run) {
        if (results == null) {
            throw new SimulatorValidationException("回测结果仓库未配置，无法冻结 resolvedSymbols");
        }
        BacktestResult result = results.findByRunId(run.runId())
                .orElseThrow(() -> new SimulatorValidationException(
                        "来源回测缺少结果，无法冻结 runtime.resolvedSymbols"));
        Object rawSymbols = result.runtime() == null ? null : result.runtime().get("resolvedSymbols");
        if (!(rawSymbols instanceof List<?> values) || values.isEmpty()) {
            throw new SimulatorValidationException("来源回测结果缺少非空 runtime.resolvedSymbols");
        }
        LinkedHashSet<String> symbols = new LinkedHashSet<>();
        for (Object value : values) {
            String symbol = value == null ? "" : String.valueOf(value).trim();
            if (symbol.isBlank() || !symbols.add(symbol)) {
                throw new SimulatorValidationException("runtime.resolvedSymbols 含空值或重复值");
            }
        }
        return List.copyOf(symbols);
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

    /** 把能力阻断项拼成可直接展示的一句话；避免把技术错误码单独抛给用户。 */
    private static String eligibilityMessage(ExecutionCapabilities.Eligibility eligibility) {
        StringBuilder message = new StringBuilder("策略不支持模拟盘：");
        for (int index = 0; index < eligibility.blockers().size(); index++) {
            Object text = eligibility.blockers().get(index).get("message");
            if (index > 0) message.append("；");
            message.append(text == null ? "未知阻断项" : text);
        }
        return message.toString();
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

    private static Integer positiveInteger(Object value) {
        if (value == null || value instanceof Boolean) {
            return null;
        }
        try {
            int parsed = new BigDecimal(String.valueOf(value).trim()).intValueExact();
            return parsed >= 1 ? parsed : null;
        } catch (RuntimeException exception) {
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
