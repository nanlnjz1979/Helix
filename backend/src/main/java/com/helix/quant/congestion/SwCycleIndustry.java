package com.helix.quant.congestion;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * 单个行业的周期状态。
 *
 * <p>状态由「拥挤度水平 × 价格方向」组合得出，口径在 stockdata 侧
 * （{@code stocks/sw_cycle.py}），Helix 只透传，不重算——重算必然出现
 * 两处口径漂移。</p>
 *
 * @param name       行业中文名
 * @param indexCode  申万指数代码；无对应指数时为 null
 * @param date       该状态对应的交易日
 * @param phase      周期状态：主升/启动/预热/降温/退潮/冰点/未知
 * @param congestion 拥挤度分位（0-100），两个拥挤度分位的均值
 * @param momentum20 20 个交易日涨跌幅（%）；历史不足时为 null
 * @param return5    5 个交易日涨跌幅（%）；历史不足时为 null
 * @param return20   20 个交易日涨跌幅（%）；历史不足时为 null
 * @param phaseSeries      逐日周期状态序列，点位为 [日期轴下标, 状态名]
 * @param congestionSeries 逐日拥挤度序列，点位为 [日期轴下标, 拥挤度分位]
 */
public record SwCycleIndustry(
        String name,
        String indexCode,
        String date,
        String phase,
        double congestion,
        Double momentum20,
        Double return5,
        Double return20,
        List<PhasePoint> phaseSeries,
        List<ValuePoint> congestionSeries) {

    public SwCycleIndustry {
        phaseSeries = phaseSeries == null ? List.of() : List.copyOf(phaseSeries);
        congestionSeries = congestionSeries == null ? List.of() : List.copyOf(congestionSeries);
    }

    static SwCycleIndustry from(JsonNode node) {
        return new SwCycleIndustry(
                node.path("name").asText(""),
                node.path("indexCode").isNull() ? null : node.path("indexCode").asText(null),
                node.path("date").asText(""),
                node.path("phase").asText(""),
                node.path("congestion").asDouble(0.0),
                readNullableDouble(node.path("momentum20")),
                readNullableDouble(node.path("return5")),
                readNullableDouble(node.path("return20")),
                readPhasePoints(node.path("phaseSeries")),
                readValuePoints(node.path("congestionSeries")));
    }

    /**
     * 读取可能为 null 的数值。
     *
     * <p>收益类字段在历史不足时是 null 而不是 0：0 会被前端画成「涨跌 0%」，
     * 掩盖「算不出来」。</p>
     */
    private static Double readNullableDouble(JsonNode node) {
        if (node.isMissingNode() || node.isNull() || !node.isNumber()) {
            return null;
        }
        return node.asDouble();
    }

    /**
     * 读取逐日状态序列。
     *
     * <p>点位是 [日期轴下标, 状态名] 二元数组，与拥挤度契约的 series 形状
     * 一致；拍平或改成对象会让前端热力图静默变成空格子。</p>
     */
    private static List<PhasePoint> readPhasePoints(JsonNode node) {
        List<PhasePoint> points = new ArrayList<>();
        if (!node.isArray()) {
            return points;
        }
        for (JsonNode pair : node) {
            if (!pair.isArray() || pair.size() < 2) {
                continue;
            }
            points.add(new PhasePoint(pair.get(0).asInt(), pair.get(1).asText("")));
        }
        return points;
    }

    /** 读取逐日拥挤度序列，点位是 [日期轴下标, 分位值] 二元数组。 */
    private static List<ValuePoint> readValuePoints(JsonNode node) {
        List<ValuePoint> points = new ArrayList<>();
        if (!node.isArray()) {
            return points;
        }
        for (JsonNode pair : node) {
            if (!pair.isArray() || pair.size() < 2) {
                continue;
            }
            points.add(new ValuePoint(pair.get(0).asInt(), pair.get(1).asDouble()));
        }
        return points;
    }

    /**
     * 逐日周期状态点位：日期轴下标 + 状态名。
     *
     * <p>序列化为 <code>[index, phase]</code> 二元数组，而不是
     * <code>{index,phase}</code> 对象，以匹配 stockdata 契约与 OpenAPI
     * 声明；前端 {@code toDensePhases} 按下标读点位，若改成对象，
     * 热力图格子会全部为空。</p>
     *
     * @param index 日期轴下标
     * @param phase 状态名
     */
    public record PhasePoint(int index, String phase) {
        @JsonValue
        public List<Object> toPair() {
            return List.of(index, phase);
        }
    }

    /**
     * 逐日拥挤度点位：日期轴下标 + 分位值。
     *
     * <p>序列化为 <code>[index, value]</code> 二元数组，与逐日状态点位
     * 保持同一种形状。</p>
     *
     * @param index 日期轴下标
     * @param value 拥挤度分位（0-100）
     */
    public record ValuePoint(int index, double value) {
        @JsonValue
        public List<Object> toPair() {
            return List.of(index, value);
        }
    }
}

