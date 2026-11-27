package com.helix.quant.simulator;

import com.helix.quant.backtest.BacktestNotFoundException;
import com.helix.quant.backtest.BacktestRunRepository;
import com.helix.quant.backtest.BacktestRunSnapshot;
import com.helix.quant.backtest.BacktestRunStatus;
import com.helix.quant.capability.ExecutionCapabilities;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模拟资格预检：从一次回测的冻结快照计算「这次回测能否创建模拟会话」。
 *
 * <p>校验只读快照，不读当前策略源码。因此旧回测不会因为后来升级策略而突然
 * 变得可模拟——这是不可变快照的刻意约束。</p>
 */
@Service
public class SimulationEligibilityService {
    private final BacktestRunRepository runs;

    public SimulationEligibilityService(BacktestRunRepository runs) {
        this.runs = runs;
    }

    public SimulationEligibility check(String ownerId, String runId) {
        BacktestRunSnapshot run = runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        Map<String, Object> snapshot = run.requestSnapshot() == null
                ? Map.of() : run.requestSnapshot();
        Map<String, Object> capabilities = ExecutionCapabilities.normalize(
                map(snapshot.get("executionCapabilities")),
                map(snapshot.get("parameterSchema")),
                text(snapshot.get("strategyCode")),
                text(snapshot.get("strategyEntryPoint")));
        ExecutionCapabilities.Eligibility eligibility =
                ExecutionCapabilities.eligibility(capabilities);

        List<Map<String, Object>> blockers = new ArrayList<>();
        if (run.status() != BacktestRunStatus.SUCCEEDED) {
            blockers.add(ExecutionCapabilities.blocker(
                    "BACKTEST_NOT_SUCCEEDED",
                    "仅成功回测可以创建模拟会话，当前状态：" + run.status()));
        }
        blockers.addAll(eligibility.blockers());
        return new SimulationEligibility(
                runId,
                blockers.isEmpty() && eligibility.supported(),
                run.status().name(),
                eligibility.stateOwnership(),
                blockers,
                capabilities);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> raw
                ? new LinkedHashMap<>((Map<String, Object>) raw) : null;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
