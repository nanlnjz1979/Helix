package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 行业成分股的行情快照。
 *
 * <p>收益字段在历史不足、停牌或当日无行情时为 {@code null}，前端显示
 * {@code --}；不能用 0 代替，否则会被读成「平盘」。</p>
 *
 * @param code   股票代码
 * @param name   股票名称
 * @param close  当日收盘价；无行情时为 null
 * @param amount 当日成交额（亿元）；无行情时为 null
 * @param pct1d  当日涨跌幅（%）
 * @param pct5d  5 个交易日涨跌幅（%）
 * @param pct20d 20 个交易日涨跌幅（%）
 */
public record SwConstituentStock(
        String code,
        String name,
        Double close,
        Double amount,
        Double pct1d,
        Double pct5d,
        Double pct20d) {

    static SwConstituentStock from(JsonNode node) {
        return new SwConstituentStock(
                node.path("code").asText(""),
                node.path("name").asText(""),
                readNullableDouble(node.path("close")),
                readNullableDouble(node.path("amount")),
                readNullableDouble(node.path("pct1d")),
                readNullableDouble(node.path("pct5d")),
                readNullableDouble(node.path("pct20d")));
    }

    static Double readNullableDouble(JsonNode node) {
        if (node.isMissingNode() || node.isNull() || !node.isNumber()) {
            return null;
        }
        return node.asDouble();
    }
}
