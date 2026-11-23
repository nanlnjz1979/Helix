package com.helix.quant.congestion;

import java.util.List;
import java.util.Map;

/**
 * 申万行业拥挤度矩阵：一组日期轴 × 两级行业的分位序列。
 *
 * @param coverageStart 表内实际覆盖起点
 * @param coverageEnd   表内实际覆盖终点
 * @param dates         交易日轴，升序
 * @param levels        层级 → 行业列表；一级 31 个、二级 131 个
 */
public record SwCongestionMatrix(
        String coverageStart,
        String coverageEnd,
        List<String> dates,
        Map<String, List<SwCongestionIndustry>> levels) {

    public SwCongestionMatrix {
        dates = dates == null ? List.of() : List.copyOf(dates);
        levels = levels == null ? Map.of() : Map.copyOf(levels);
    }
}
