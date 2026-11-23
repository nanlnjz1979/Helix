package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 参与机会筛选的板块。
 *
 * <p>只有 {@code phase} 为「预热」或「启动」的板块会进入候选筛选；
 * 「主升」也返回，是让前端明确告诉用户「这个板块已经涨热了，不纳入候选」。</p>
 *
 * @param name       行业中文名
 * @param indexCode  申万指数代码；无对应指数时为 null
 * @param phase      周期状态：主升/启动/预热
 * @param congestion as-of 重算的拥挤度分位（0-100）
 * @param momentum20 行业指数 20 个交易日涨跌幅（%）
 */
public record SwCandidateIndustry(
        String name,
        String indexCode,
        String phase,
        double congestion,
        Double momentum20) {

    static SwCandidateIndustry from(JsonNode node) {
        return new SwCandidateIndustry(
                node.path("name").asText(""),
                node.path("indexCode").isNull() ? null : node.path("indexCode").asText(null),
                node.path("phase").asText(""),
                node.path("congestion").asDouble(0.0),
                readNullableDouble(node.path("momentum20")));
    }

    private static Double readNullableDouble(JsonNode node) {
        if (node.isMissingNode() || node.isNull() || !node.isNumber()) {
            return null;
        }
        return node.asDouble();
    }
}
