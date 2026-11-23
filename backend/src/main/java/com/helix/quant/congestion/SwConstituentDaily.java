package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * 单只股票的日线序列。
 *
 * <p>供拥挤度抽屉展开个股时画 K 线与量能。价格是前复权：不复权价在除权日
 * 会出现假跳空，而前复权的最新一根等于真实报价，与成分股列表里的「现价」
 * 一致（后复权的最新价是历史价乘累计因子，与列表并排出现会被误读成数据错）。
 * 成交量与换手率是原始值（复权不影响成交额与换手率本身）。</p>
 *
 * @param code   股票代码
 * @param name   股票名称；查不到时为空串
 * @param date   序列最后一个交易日
 * @param adjust 复权口径，恒为 qfq
 * @param series 按日期升序的日线
 */
public record SwConstituentDaily(
        String code,
        String name,
        String date,
        String adjust,
        List<SwConstituentDailyBar> series) {

    public SwConstituentDaily {
        series = series == null ? List.of() : List.copyOf(series);
    }

    static SwConstituentDaily from(JsonNode node) {
        List<SwConstituentDailyBar> series = new ArrayList<>();
        for (JsonNode item : node.path("series")) {
            series.add(SwConstituentDailyBar.from(item));
        }
        return new SwConstituentDaily(
                node.path("code").asText(""),
                node.path("name").asText(""),
                node.path("date").asText(""),
                node.path("adjust").asText(""),
                series);
    }
}
