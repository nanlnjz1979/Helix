package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * 行业成分股的当日汇总。
 *
 * @param up          上涨家数
 * @param down        下跌家数
 * @param flat        平盘家数
 * @param noQuote     停牌、无行情或历史不足一日的家数
 * @param medianPct1d 当日涨跌幅中位数（%）；无可统计样本时为 null
 * @param avgPct1d    当日涨跌幅算术平均（%）；无可统计样本时为 null
 * @param amount      当日合计成交额（亿元）
 * @param distribution 按当日涨跌幅分组的分布
 */
public record SwConstituentSummary(
        int up,
        int down,
        int flat,
        int noQuote,
        Double medianPct1d,
        Double avgPct1d,
        double amount,
        List<SwConstituentBucket> distribution) {

    public SwConstituentSummary {
        distribution = distribution == null ? List.of() : List.copyOf(distribution);
    }

    static SwConstituentSummary from(JsonNode node) {
        List<SwConstituentBucket> buckets = new ArrayList<>();
        for (JsonNode item : node.path("distribution")) {
            buckets.add(SwConstituentBucket.from(item));
        }
        return new SwConstituentSummary(
                node.path("up").asInt(0),
                node.path("down").asInt(0),
                node.path("flat").asInt(0),
                node.path("noQuote").asInt(0),
                SwConstituentStock.readNullableDouble(node.path("medianPct1d")),
                SwConstituentStock.readNullableDouble(node.path("avgPct1d")),
                node.path("amount").asDouble(0.0),
                buckets);
    }
}
