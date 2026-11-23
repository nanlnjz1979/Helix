package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 涨跌分布区间。
 *
 * <p>区间边界由 stockdata 定义，Helix 不重新分桶，避免两处口径漂移。</p>
 *
 * @param label 展示标签
 * @param min   下界（%）；无下界时为 null
 * @param max   上界（%）；无上界时为 null
 * @param count 成分股数
 */
public record SwConstituentBucket(String label, Double min, Double max, int count) {

    static SwConstituentBucket from(JsonNode node) {
        return new SwConstituentBucket(
                node.path("label").asText(""),
                SwConstituentStock.readNullableDouble(node.path("min")),
                SwConstituentStock.readNullableDouble(node.path("max")),
                node.path("count").asInt(0));
    }
}
