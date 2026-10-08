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

    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests) {
        this(sessions, backtests, null);
    }

    @Autowired
    public SimulatorSessionService(SimulatorSessionRepository sessions, BacktestRunRepository backtests,
                                   BacktestCatalogRepository catalog) {
        this.sessions = sessions;
        this.backtests = backtests;
        this.catalog = catalog;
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
        BigDecimal initialCapital = decimal(snapshot.get("initialCapital"));
        if (initialCapital == null || initialCapital.signum() <= 0) {
            throw new SimulatorValidationException("回测快照缺少有效初始资金");
        }

        DatasetBounds bounds = resolveDatasetBounds(dataset);
        boolean explicitStart = request.startDate() != null;
        LocalDate startDate = explicitStart
                ? request.startDate()
                : defaultStartAfterBacktest(snapshot, bounds);
        if (startDate.isBefore(bounds.coverageStart())) {
            throw new SimulatorValidationException(
                    "startDate 不能早于数据集 coverageStart（" + bounds.coverageStart() + "）");
        }
        // 显式指定的开始日不得超过最新完整日；默认「回测结束下一交易日」允许略超前，等数据就绪再推进
        if (explicitStart && startDate.isAfter(bounds.latestComplete())) {
            throw new SimulatorValidationException(
                    "startDate 不能晚于最新完整交易日（" + bounds.latestComplete() + "）");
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
        return SimulatorSessionResponse.from(sessions.insert(created));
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
                .map(SimulatorSessionResponse::from).toList());
    }

    /** 查询会话详情（校验归属当前用户）。 */
    public SimulatorSessionResponse get(String ownerId, String sessionId) {
        return SimulatorSessionResponse.from(requireOwned(ownerId, sessionId));
    }

    /** 启动会话（CREATED/PAUSED → RUNNING），已是 RUNNING 时幂等返回。 */
    @Transactional
    public SimulatorSessionResponse start(String ownerId, String sessionId) {
        SimulatorSessionRecord session = requireOwned(ownerId, sessionId);
        if ("RUNNING".equals(session.status())) {
            return SimulatorSessionResponse.from(session);
        }
        if (!"CREATED".equals(session.status()) && !"PAUSED".equals(session.status())) {
            throw new SimulatorValidationException("当前状态不可启动: " + session.status());
        }
        if (!sessions.updateStatus(sessionId, ownerId, session.status(), "RUNNING")) {
            throw new SimulatorStateConflictException(sessionId);
        }
        return SimulatorSessionResponse.from(requireOwned(ownerId, sessionId));
    }

    /** 暂停会话（RUNNING → PAUSED），已是 PAUSED 时幂等返回。 */
    @Transactional
    public SimulatorSessionResponse pause(String ownerId, String sessionId) {
        SimulatorSessionRecord session = requireOwned(ownerId, sessionId);
        if ("PAUSED".equals(session.status())) {
            return SimulatorSessionResponse.from(session);
        }
        if (!"RUNNING".equals(session.status())) {
            throw new SimulatorValidationException("仅 RUNNING 会话可暂停");
        }
        if (!sessions.updateStatus(sessionId, ownerId, "RUNNING", "PAUSED")) {
            throw new SimulatorStateConflictException(sessionId);
        }
        return SimulatorSessionResponse.from(requireOwned(ownerId, sessionId));
    }

    /** 停止会话（→ STOPPED），幂等；{@code liquidate=true} 暂不支持。 */
    @Transactional
    public SimulatorSessionResponse stop(String ownerId, String sessionId, boolean liquidate) {
        if (liquidate) {
            throw new SimulatorValidationException("M3 暂不支持 liquidate=true，请先推进后再停止");
        }
        SimulatorSessionRecord session = requireOwned(ownerId, sessionId);
        if ("STOPPED".equals(session.status())) {
            return SimulatorSessionResponse.from(session);
        }
        if (!sessions.updateStatus(sessionId, ownerId, "STOPPED")) {
            throw new SimulatorStateConflictException(sessionId);
        }
        return SimulatorSessionResponse.from(requireOwned(ownerId, sessionId));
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
