package com.helix.quant.congestion;

import java.util.List;
import java.util.Map;

/**
 * 申万行业周期状态快照。
 *
 * @param coverageEnd 状态对应的最新交易日
 * @param dates       交易日轴，升序
 * @param levels      层级 → 行业列表
 */
public record SwCycleSnapshot(
        String coverageEnd,
        List<String> dates,
        Map<String, List<SwCycleIndustry>> levels) {

    public SwCycleSnapshot {
        dates = dates == null ? List.of() : List.copyOf(dates);
        levels = levels == null ? Map.of() : Map.copyOf(levels);
    }
}

