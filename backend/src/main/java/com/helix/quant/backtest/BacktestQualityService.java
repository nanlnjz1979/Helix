package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 回测数据质量服务。
 *
 * <p>把结果的 warnings 归集为分级告警并汇总质量状态；结果不存在时返回空，结果非成功态时
 * 返回 unavailable。告警级别归一化见 {@link #severity}。</p>
 */
@Service
public class BacktestQualityService {
    private final BacktestRunRepository runs;
    private final BacktestResultRepository results;

    public BacktestQualityService(BacktestRunRepository runs, BacktestResultRepository results) {
        this.runs = runs;
        this.results = results;
    }

    /**
     * 查询指定回测的质量报告。
     *
     * @return 结果未落库时返回 {@link Optional#empty()}
     * @throws BacktestValidationException 认证主体缺失
     * @throws BacktestNotFoundException 回测不存在或不属于该主体
     */
    @Transactional(readOnly = true)
    public Optional<BacktestQualityReport> getForOwner(String runId, String ownerId) {
        if (ownerId == null || ownerId.isBlank()) throw new BacktestValidationException("认证主体缺失");
        BacktestRunSnapshot run = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        Optional<BacktestResult> result = results.findByRunId(runId);
        if (result.isEmpty()) {
            if (run.status() == BacktestRunStatus.FAILED || run.status() == BacktestRunStatus.TIMED_OUT
                    || run.status() == BacktestRunStatus.CANCELLED) {
                return Optional.of(new BacktestQualityReport(runId,
                        run.status().name().toLowerCase(java.util.Locale.ROOT), "unavailable",
                        0, 0, 0, datasetVersion(run.requestSnapshot(), null),
                        manifestHash(run.requestSnapshot(), null), List.of()));
            }
            return Optional.empty();
        }
        BacktestResult value = result.get();
        if (!"succeeded".equals(value.status())) {
            return Optional.of(new BacktestQualityReport(runId, value.status(), "unavailable", 0, 0, 0,
                    datasetVersion(run.requestSnapshot(), value.runtime()), manifestHash(run.requestSnapshot(), value.runtime()), List.of()));
        }
        List<BacktestQualityAlert> alerts = normalize(value.warnings());
        int blocking = (int) alerts.stream().filter(alert -> "blocking".equals(alert.severity())).count();
        int warning = (int) alerts.stream().filter(alert -> "warning".equals(alert.severity())).count();
        String quality = blocking > 0 ? "blocked" : warning > 0 ? "passed_with_warnings" : "passed";
        return Optional.of(new BacktestQualityReport(runId, value.status(), quality, alerts.size(), warning, blocking,
                datasetVersion(run.requestSnapshot(), value.runtime()), manifestHash(run.requestSnapshot(), value.runtime()), alerts));
    }

    private List<BacktestQualityAlert> normalize(Map<String, Object> warnings) {
        if (warnings == null || warnings.isEmpty()) return List.of();
        List<BacktestQualityAlert> alerts = new ArrayList<>();
        warnings.forEach((code, raw) -> {
            if (raw instanceof Map<?, ?> detail) {
                alerts.add(new BacktestQualityAlert(code, severity(detail.get("severity")),
                        text(detail.get("message"), code), text(detail.get("impact"), null),
                        strings(detail.get("symbols")), strings(detail.get("dates"))));
            } else {
                alerts.add(new BacktestQualityAlert(code, "warning", text(raw, code), null, List.of(), List.of()));
            }
        });
        return List.copyOf(alerts);
    }

    /** 归一化告警级别：critical/error/blocked/blocking 归为 blocking，info/notice 归为 info，其余为 warning。 */
    private String severity(Object raw) {
        String value = raw == null ? "warning" : raw.toString().trim().toLowerCase(java.util.Locale.ROOT);
        return switch (value) {
            case "critical", "error", "blocked", "blocking" -> "blocking";
            case "info", "notice" -> "info";
            default -> "warning";
        };
    }

    private List<String> strings(Object raw) {
        if (!(raw instanceof Iterable<?> values)) return List.of();
        List<String> output = new ArrayList<>();
        for (Object value : values) if (value != null && !value.toString().isBlank()) output.add(value.toString());
        return List.copyOf(output);
    }

    private String text(Object value, String fallback) {
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private String datasetVersion(Map<String, Object> snapshot, Map<String, Object> runtime) {
        Object dataset = snapshot == null ? null : snapshot.get("dataset");
        if (dataset instanceof Map<?, ?> map && map.get("version") != null) return map.get("version").toString();
        return text(snapshot == null ? null : snapshot.get("datasetVersion"),
                text(runtime == null ? null : runtime.get("dataSetVersion"), null));
    }

    private String manifestHash(Map<String, Object> snapshot, Map<String, Object> runtime) {
        Object dataset = snapshot == null ? null : snapshot.get("dataset");
        if (dataset instanceof Map<?, ?> map && map.get("manifestHash") != null) return map.get("manifestHash").toString();
        // 结果 runtime 里的键是 datasetManifestHash（Worker 实际输出）；manifestHash 只作历史兼容。
        return text(snapshot == null ? null : snapshot.get("datasetManifestHash"),
                text(runtime == null ? null : runtime.get("datasetManifestHash"),
                        text(runtime == null ? null : runtime.get("manifestHash"), null)));
    }
}
