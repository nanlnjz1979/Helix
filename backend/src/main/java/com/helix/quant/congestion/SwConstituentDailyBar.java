package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 单个交易日的日线记录。
 *
 * @param date     交易日
 * @param open     开盘价（前复权）
 * @param high     最高价（前复权）
 * @param low      最低价（前复权）
 * @param close    收盘价（前复权）
 * @param volume   成交量（股）
 * @param amount   成交额（元）
 * @param turnover 换手率（小数，0.05 表示 5%）
 */
public record SwConstituentDailyBar(
        String date,
        double open,
        double high,
        double low,
        double close,
        long volume,
        double amount,
        double turnover) {

    static SwConstituentDailyBar from(JsonNode node) {
        return new SwConstituentDailyBar(
                node.path("date").asText(""),
                node.path("open").asDouble(0.0),
                node.path("high").asDouble(0.0),
                node.path("low").asDouble(0.0),
                node.path("close").asDouble(0.0),
                node.path("volume").asLong(0L),
                node.path("amount").asDouble(0.0),
                node.path("turnover").asDouble(0.0));
    }
}
