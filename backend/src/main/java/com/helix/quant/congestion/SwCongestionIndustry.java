package com.helix.quant.congestion;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * 单个行业的拥挤度序列。
 *
 * <p>{@code turnoverRateFQuantile} 是等权换手率的历史分位（0-100），
 * {@code amountCongestionQuantile} 是成交额占比的历史分位（0-100）。
 * 两者都是分位而非原始值，原始值另存在 {@code latestTurnoverRate} /
 * {@code latestAmountRatio}。</p>
 *
 * <p>序列在对外 JSON 中挂在 {@code series} 下，每个点位是
 * {@code [日期轴下标, 分位值]} 二元数组——这与 stockdata 契约 v1 和
 * {@code docs/current/api/openapi.yaml} 一致；前端 {@code SwCongestion.js}
 * 直接按这个形状读取，拍平或改成对象都会让热力图静默变成空格子。</p>
 *
 * @param code       行业编码：一级为 {@code L1:<名称>}，二级为 {@code L2:<申万指数代码>}
 * @param name       行业中文名
 * @param level      行业层级：{@code "1"} 或 {@code "2"}
 * @param parent     所属一级行业名；一级行业为空串
 * @param constituentCount 当日有行情的成分股数
 */
public record SwCongestionIndustry(
        String code,
        String name,
        String level,
        String parent,
        int constituentCount,
        double latestTurnoverRate,
        double latestAmountRatio,
        double latestTurnoverRateFQuantile,
        double latestAmountCongestionQuantile,
        @JsonProperty("series") Series series) {

    public SwCongestionIndustry {
        series = series == null ? new Series(List.of(), List.of()) : series;
    }

    /**
     * 便捷构造：从两条点位列表构造行业对象。
     *
     * <p>点位以 {@link SeriesPoint} 表达，对外序列化时转成二元数组。</p>
     */
    public SwCongestionIndustry(
            String code, String name, String level, String parent, int constituentCount,
            double latestTurnoverRate, double latestAmountRatio,
            double latestTurnoverRateFQuantile, double latestAmountCongestionQuantile,
            List<SeriesPoint> turnoverRateFQuantile, List<SeriesPoint> amountCongestionQuantile) {
        this(code, name, level, parent, constituentCount, latestTurnoverRate, latestAmountRatio,
                latestTurnoverRateFQuantile, latestAmountCongestionQuantile,
                new Series(turnoverRateFQuantile, amountCongestionQuantile));
    }

    /** 等权换手率分位序列；等价于 {@code series().turnoverRateFQuantile()}。 */
    public List<SeriesPoint> turnoverRateFQuantile() {
        return series.turnoverRateFQuantile();
    }

    /** 成交额占比分位序列；等价于 {@code series().amountCongestionQuantile()}。 */
    public List<SeriesPoint> amountCongestionQuantile() {
        return series.amountCongestionQuantile();
    }

    static SwCongestionIndustry from(JsonNode node) {
        JsonNode seriesNode = node.path("series");
        return new SwCongestionIndustry(
                node.path("code").asText(""),
                node.path("name").asText(""),
                node.path("level").asText(""),
                node.path("parent").asText(""),
                node.path("constituentCount").asInt(0),
                node.path("latestTurnoverRate").asDouble(0.0),
                node.path("latestAmountRatio").asDouble(0.0),
                node.path("latestTurnoverRateFQuantile").asDouble(0.0),
                node.path("latestAmountCongestionQuantile").asDouble(0.0),
                readSeries(seriesNode.path("turnoverRateFQuantile")),
                readSeries(seriesNode.path("amountCongestionQuantile")));
    }

    private static List<SeriesPoint> readSeries(JsonNode node) {
        List<SeriesPoint> points = new ArrayList<>();
        if (!node.isArray()) {
            return points;
        }
        for (JsonNode pair : node) {
            if (!pair.isArray() || pair.size() < 2) {
                continue;
            }
            points.add(new SeriesPoint(pair.get(0).asInt(), pair.get(1).asDouble()));
        }
        return points;
    }

    /**
     * 两条指标序列。字段名与契约一致，各自在 JSON 里是点位数组。
     */
    public record Series(
            @JsonProperty("turnoverRateFQuantile") List<SeriesPoint> turnoverRateFQuantile,
            @JsonProperty("amountCongestionQuantile") List<SeriesPoint> amountCongestionQuantile) {

        public Series {
            turnoverRateFQuantile = turnoverRateFQuantile == null ? List.of() : List.copyOf(turnoverRateFQuantile);
            amountCongestionQuantile =
                    amountCongestionQuantile == null ? List.of() : List.copyOf(amountCongestionQuantile);
        }
    }

    /**
     * 序列上的一点：日期轴下标 + 分位值。
     *
     * <p>序列化为 {@code [index, value]} 二元数组，而不是 {@code {index,value}}，
     * 以匹配 stockdata 契约与 OpenAPI 声明。</p>
     */
    public record SeriesPoint(int index, double value) {
        /**
         * 整体序列化为 {@code [index, value]} 二元数组。
         *
         * <p>用 {@code @JsonValue} 而不是普通访问器，是因为契约要求点位是数组；
         * 若序列化成 {@code {index,value}} 对象，前端的 {@code toDense} 解析不到
         * 下标，热力图格子会全部为空。</p>
         */
        @JsonValue
        public List<Object> toPair() {
            return List.of(index, value);
        }
    }
}
