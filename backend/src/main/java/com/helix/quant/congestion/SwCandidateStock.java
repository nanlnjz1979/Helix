package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 一只候选个股及其规则证据。
 *
 * <p>前端列表按 {@code group} 分组，并把 {@code rules} 逐条展示成
 * 「通过 / 未通过」标签；{@code overheated} 是独立的风险提示，不进入正向分组。</p>
 *
 * @param code                 6 位股票代码
 * @param name                 股票简称；stock_info 缺失时为空串
 * @param industry             所属申万行业
 * @param industryCode         行业指数代码
 * @param industryPhase        所属板块周期状态
 * @param industryCongestion   所属板块拥挤度分位
 * @param return20             个股 20 个交易日涨跌幅（%）
 * @param relStrength          相对板块强度（百分点）
 * @param selfTurnoverQuantile 个股自身换手率历史分位（0-100）
 * @param singleDayShare       最大单日涨幅占总涨幅比例（0-1）；总涨幅非正时为 null
 * @param amount20             近 20 个交易日日均成交额（元）
 * @param roe                  as-of 最新报告期 ROE
 * @param operatingCashFlow    as-of 最新报告期经营现金流
 * @param rules                四条规则是否通过
 * @param overheated           自身换手分位是否达到过热阈值
 * @param group                分组：notCrowded / moderate / overheated / other
 */
public record SwCandidateStock(
        String code,
        String name,
        String industry,
        String industryCode,
        String industryPhase,
        double industryCongestion,
        Double return20,
        double relStrength,
        Double selfTurnoverQuantile,
        Double singleDayShare,
        double amount20,
        Double roe,
        Double operatingCashFlow,
        SwCandidateRules rules,
        boolean overheated,
        String group) {

    static SwCandidateStock from(JsonNode node) {
        return new SwCandidateStock(
                node.path("code").asText(""),
                node.path("name").asText(""),
                node.path("industry").asText(""),
                node.path("industryCode").isNull() ? null : node.path("industryCode").asText(null),
                node.path("industryPhase").asText(""),
                node.path("industryCongestion").asDouble(0.0),
                readNullableDouble(node.path("return20")),
                node.path("relStrength").asDouble(0.0),
                readNullableDouble(node.path("selfTurnoverQuantile")),
                readNullableDouble(node.path("singleDayShare")),
                node.path("amount20").asDouble(0.0),
                readNullableDouble(node.path("roe")),
                readNullableDouble(node.path("operatingCashFlow")),
                SwCandidateRules.from(node.path("rules")),
                node.path("overheated").asBoolean(false),
                node.path("group").asText("other"));
    }

    /**
     * 读取可能为 null 的数值。
     *
     * <p>收益与财务字段缺失时是 null 而不是 0：0 会被前端画成「0%」或
     * 「ROE 为 0 但通过」，掩盖「算不出来」。</p>
     */
    private static Double readNullableDouble(JsonNode node) {
        if (node.isMissingNode() || node.isNull() || !node.isNumber()) {
            return null;
        }
        return node.asDouble();
    }
}
