package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 回测对比服务。
 *
 * <p>仅允许对比同一 owner 下两次「成功」且结果已持久化的回测。输出包含可比性告警、
 * 参数/环境差异与按日期对齐的净值、回撤曲线。</p>
 */
@Service
public class BacktestComparisonService {
    // 可比性告警比较的字段：任一不一致即提示两侧不可直接比较
    private static final List<String> COMPARABILITY_FIELDS = List.of(
            "currency", "benchmark", "initialCapital", "dateRange", "dataset");
    // 环境差异比较的字段：取自结果 runtime，用于区分运行环境导致的差异。
    // 键名必须用 Worker 实际输出的名字（m/worker/backtest.py 的 result["runtime"]）——
    // 此前写的是 sdkVersion/dataSetVersion，那两个键在结果里根本不存在，于是 environment()
    // 恒为空 Map，「环境差异」一节永远不显示。
    private static final List<String> ENVIRONMENT_FIELDS = List.of(
            "qwesdkVersion", "workerImageDigest", "datasetManifestHash");

    private final BacktestRunRepository runs;
    private final BacktestResultRepository results;

    public BacktestComparisonService(BacktestRunRepository runs, BacktestResultRepository results) {
        this.runs = runs;
        this.results = results;
    }

    /**
     * 对比两次回测。
     *
     * @param ownerId 归属主体，两次回测都必须属于该主体
     * @param request 左右两侧 runId，必须不同
     * @return 对比结果（含可比性告警、参数/环境差异与对齐曲线）
     * @throws BacktestValidationException 参数缺失、两侧相同，或任一回测非成功态/结果未就绪
     * @throws BacktestNotFoundException 任一回测不存在或不属于该主体
     */
    @Transactional(readOnly = true)
    public BacktestComparison compare(String ownerId, CompareBacktestsRequest request) {
        validate(ownerId, request);
        if (request.leftRunId().equals(request.rightRunId())) {
            throw new BacktestValidationException("比较必须选择两个不同的回测");
        }

        BacktestRunSnapshot leftRun = ownedSuccessfulRun(request.leftRunId(), ownerId);
        BacktestRunSnapshot rightRun = ownedSuccessfulRun(request.rightRunId(), ownerId);
        BacktestResult leftResult = resultFor(leftRun.runId());
        BacktestResult rightResult = resultFor(rightRun.runId());

        Map<String, Object> leftParameters = mapValue(leftRun.requestSnapshot(), "parameters");
        Map<String, Object> rightParameters = mapValue(rightRun.requestSnapshot(), "parameters");
        Map<String, Object> leftEnvironment = environment(leftResult.runtime());
        Map<String, Object> rightEnvironment = environment(rightResult.runtime());

        return new BacktestComparison(
                new BacktestComparisonSide(leftRun.runId(), safeMap(leftResult.summary()), leftParameters, leftEnvironment),
                new BacktestComparisonSide(rightRun.runId(), safeMap(rightResult.summary()), rightParameters, rightEnvironment),
                comparabilityWarnings(leftRun.requestSnapshot(), rightRun.requestSnapshot()),
                diffNested(leftParameters, rightParameters, "parameters"),
                diffNested(leftEnvironment, rightEnvironment, "runtime"),
                Map.of(
                        "equityCurve", alignSeries(leftResult.series(), rightResult.series(), "equityCurve", "normalizedValue"),
                        "drawdownCurve", alignSeries(leftResult.series(), rightResult.series(), "drawdownCurve", "drawdown")));
    }

    private BacktestRunSnapshot ownedSuccessfulRun(String runId, String ownerId) {
        BacktestRunSnapshot run = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        if (run.status() != BacktestRunStatus.SUCCEEDED) {
            throw new BacktestValidationException("只有成功的回测才能比较");
        }
        return run;
    }

    private BacktestResult resultFor(String runId) {
        return results.findByRunId(runId)
                .filter(result -> "succeeded".equals(result.status()))
                .orElseThrow(() -> new BacktestValidationException("回测结果尚未就绪"));
    }

    private List<String> comparabilityWarnings(Map<String, Object> left, Map<String, Object> right) {
        List<String> warnings = new ArrayList<>();
        for (String field : COMPARABILITY_FIELDS) {
            Object leftValue = left == null ? null : left.get(field);
            Object rightValue = right == null ? null : right.get(field);
            if (!java.util.Objects.equals(leftValue, rightValue)) {
                warnings.add(switch (field) {
                    case "dataset" -> "数据集版本不同";
                    case "dateRange" -> "回测日期区间不同";
                    case "currency" -> "币种不同";
                    case "benchmark" -> "基准不同";
                    case "initialCapital" -> "初始资金不同";
                    default -> field + " 不同";
                });
            }
        }
        return List.copyOf(warnings);
    }

    private Map<String, Object> diffNested(Map<String, Object> left, Map<String, Object> right, String prefix) {
        Map<String, Object> diff = new LinkedHashMap<>();
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(left.keySet());
        keys.addAll(right.keySet());
        for (String key : keys) {
            Object leftValue = left.get(key);
            Object rightValue = right.get(key);
            if (!java.util.Objects.equals(leftValue, rightValue)) {
                Map<String, Object> values = new LinkedHashMap<>();
                values.put("left", leftValue);
                values.put("right", rightValue);
                diff.put(prefix + "." + key, Collections.unmodifiableMap(values));
            }
        }
        return Collections.unmodifiableMap(diff);
    }

    /**
     * 按日期对齐两条曲线序列，某一侧缺失的日期对应值为 null。
     *
     * <p>以两侧日期并集升序输出，每行结构 {@code {date, left, right}}，便于前端直接绘图。</p>
     */
    private List<Map<String, Object>> alignSeries(Map<String, Object> leftSeries,
                                                   Map<String, Object> rightSeries,
                                                   String seriesName,
                                                   String valueName) {
        Map<String, Object> left = seriesByDate(leftSeries, seriesName, valueName);
        Map<String, Object> right = seriesByDate(rightSeries, seriesName, valueName);
        Set<String> dates = new TreeSet<>();
        dates.addAll(left.keySet());
        dates.addAll(right.keySet());
        return dates.stream()
                .map(date -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("date", date);
                    row.put("left", left.get(date));
                    row.put("right", right.get(date));
                    return Collections.unmodifiableMap(row);
                })
                .toList();
    }

    private Map<String, Object> seriesByDate(Map<String, Object> series, String seriesName, String valueName) {
        Object raw = series == null ? null : series.get(seriesName);
        if (!(raw instanceof Iterable<?> iterable)) return Map.of();
        Map<String, Object> values = new LinkedHashMap<>();
        for (Object item : iterable) {
            if (!(item instanceof Map<?, ?> point)) continue;
            Object date = point.get("date");
            if (date != null && point.containsKey(valueName)) values.put(date.toString(), point.get(valueName));
        }
        return values;
    }

    private Map<String, Object> environment(Map<String, Object> runtime) {
        if (runtime == null) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        for (String field : ENVIRONMENT_FIELDS) if (runtime.containsKey(field)) result.put(field, runtime.get(field));
        return Collections.unmodifiableMap(result);
    }

    private Map<String, Object> mapValue(Map<String, Object> source, String key) {
        if (source == null || !(source.get(key) instanceof Map<?, ?> raw)) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((name, value) -> {
            if (name instanceof String) result.put((String) name, value);
        });
        return Collections.unmodifiableMap(result);
    }

    private Map<String, Object> safeMap(Map<String, Object> value) {
        return value == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(value));
    }

    private void validate(String ownerId, CompareBacktestsRequest request) {
        if (ownerId == null || ownerId.isBlank()) throw new BacktestValidationException("认证主体缺失");
        if (request == null || request.leftRunId() == null || request.leftRunId().isBlank()
                || request.rightRunId() == null || request.rightRunId().isBlank()) {
            throw new BacktestValidationException("leftRunId 和 rightRunId 不能为空");
        }
    }
}
