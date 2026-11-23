package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 候选筛选的截断前计数。
 *
 * <p>{@code stocks} 数组会按「每板块最多 5 条 + 每板块过热 2 条 + 总量 300 条」
 * 截断，所以页面上的「候选数」必须用 {@code candidateCount}，不能用列表长度——
 * 否则用户会以为列表就是全部候选。</p>
 *
 * @param industryCount      当日价格向上的板块数（含主升）
 * @param studyIndustryCount 参与筛选的板块数（预热 + 启动）
 * @param candidateCount     通过硬筛且未过热的候选数（截断前）
 * @param overheatedCount    自身换手分位达到过热阈值的个股数（截断前）
 * @param returnedCount      stocks 数组实际返回条数
 */
public record SwCandidateSummary(
        int industryCount,
        int studyIndustryCount,
        int candidateCount,
        int overheatedCount,
        int returnedCount) {

    static SwCandidateSummary from(JsonNode node) {
        return new SwCandidateSummary(
                node.path("industryCount").asInt(0),
                node.path("studyIndustryCount").asInt(0),
                node.path("candidateCount").asInt(0),
                node.path("overheatedCount").asInt(0),
                node.path("returnedCount").asInt(0));
    }
}
