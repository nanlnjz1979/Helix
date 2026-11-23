package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 本次候选筛选使用的阈值与规则开关。
 *
 * <p>页面把它回显在筛选区，保证用户看到的候选与「当时的阈值」可对应；
 * 服务端也会把它放进缓存键，避免不同阈值命中同一份缓存。</p>
 *
 * @param selfQuantileMax      个股自身换手分位上限
 * @param relStrengthMin       相对板块强度下限（百分点）
 * @param singleDayShareMax    最大单日涨幅占比上限
 * @param enableNotCrowded     是否把「不拥挤」作为分组条件
 * @param enableModerateGain   是否把「涨幅温和」作为分组条件
 * @param enableFundamental    是否把基本面为正作为硬筛条件
 * @param enableRelStrong      是否把相对强度作为硬筛条件
 */
public record SwCandidateThresholds(
        double selfQuantileMax,
        double relStrengthMin,
        double singleDayShareMax,
        boolean enableNotCrowded,
        boolean enableModerateGain,
        boolean enableFundamental,
        boolean enableRelStrong) {

    static SwCandidateThresholds from(JsonNode node) {
        return new SwCandidateThresholds(
                node.path("selfQuantileMax").asDouble(70.0),
                node.path("relStrengthMin").asDouble(15.0),
                node.path("singleDayShareMax").asDouble(0.4),
                node.path("enableNotCrowded").asBoolean(true),
                node.path("enableModerateGain").asBoolean(true),
                node.path("enableFundamental").asBoolean(false),
                node.path("enableRelStrong").asBoolean(false));
    }
}
