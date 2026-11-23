package com.helix.quant.congestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Helix 对外 JSON 与 OpenAPI / stockdata 契约的结构一致性测试。
 *
 * <p>前端 {@code SwCongestion.js} 读取 {@code series.turnoverRateFQuantile}
 * 且每个点位是 {@code [下标, 分位值]} 二元数组；如果 Java 把序列拍平到行业对象
 * 顶层、或把点位序列化成 {@code {index,value}} 对象，前端热力图会静默变成全空
 * 格子。这类问题不会抛异常，只能靠结构断言拦住。</p>
 */
class SwCongestionContractTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    private SwCongestionMatrix sampleMatrix() {
        SwCongestionIndustry industry = new SwCongestionIndustry(
                "L2:801766.SI", "影视院线", "2", "传媒", 19,
                0.1193, 1.204, 99.74, 94.96,
                List.of(new SwCongestionIndustry.SeriesPoint(0, 97.11),
                        new SwCongestionIndustry.SeriesPoint(1, 99.74)),
                List.of(new SwCongestionIndustry.SeriesPoint(0, 92.38),
                        new SwCongestionIndustry.SeriesPoint(1, 94.96)));
        return new SwCongestionMatrix("2010-01-04", "2026-11-13",
                List.of("2026-11-12", "2026-11-13"), Map.of("2", List.of(industry)));
    }

    @Test
    void industryExposesSeriesObjectWithBothMetrics() throws Exception {
        JsonNode industry = objectMapper.readTree(objectMapper.writeValueAsString(sampleMatrix()))
                .path("levels").path("2").get(0);

        assertThat(industry.has("series")).isTrue();
        JsonNode series = industry.path("series");
        assertThat(series.isObject()).isTrue();
        assertThat(series.has("turnoverRateFQuantile")).isTrue();
        assertThat(series.has("amountCongestionQuantile")).isTrue();
    }

    @Test
    void seriesPointsAreTwoElementNumericArrays() throws Exception {
        JsonNode points = objectMapper.readTree(objectMapper.writeValueAsString(sampleMatrix()))
                .path("levels").path("2").get(0)
                .path("series").path("turnoverRateFQuantile");

        assertThat(points.isArray()).isTrue();
        assertThat(points.size()).isEqualTo(2);
        for (JsonNode point : points) {
            assertThat(point.isArray()).isTrue();
            assertThat(point.size()).isEqualTo(2);
            assertThat(point.get(0).isNumber()).isTrue();
            assertThat(point.get(1).isNumber()).isTrue();
        }
        assertThat(points.get(0).get(1).asDouble()).isEqualTo(97.11);
    }

    @Test
    void industryDoesNotLeakFlatSeriesFields() throws Exception {
        JsonNode industry = objectMapper.readTree(objectMapper.writeValueAsString(sampleMatrix()))
                .path("levels").path("2").get(0);

        assertThat(industry.has("turnoverRateFQuantile")).isFalse();
        assertThat(industry.has("amountCongestionQuantile")).isFalse();
    }

    @Test
    void matrixJsonKeepsDatesAndLevelsAligned() throws Exception {
        ArrayNode dates = objectMapper.createArrayNode().add("2026-11-12").add("2026-11-13");
        com.fasterxml.jackson.databind.node.ObjectNode root = objectMapper.createObjectNode()
                .put("contractVersion", "1.0.0")
                .put("success", true)
                .put("coverageStart", "2010-01-04")
                .put("coverageEnd", "2026-11-13")
                .set("dates", dates);
        com.fasterxml.jackson.databind.node.ObjectNode levels = objectMapper.createObjectNode();
        levels.set("2", objectMapper.createArrayNode().add(objectMapper.readTree(
                "{\"code\":\"L2:801766.SI\",\"name\":\"影视院线\",\"level\":\"2\",\"parent\":\"传媒\","
                        + "\"constituentCount\":19,\"latestTurnoverRate\":0.1193,\"latestAmountRatio\":1.204,"
                        + "\"latestTurnoverRateFQuantile\":99.74,\"latestAmountCongestionQuantile\":94.96,"
                        + "\"series\":{\"turnoverRateFQuantile\":[[0,97.11],[1,99.74]],"
                        + "\"amountCongestionQuantile\":[[0,92.38],[1,94.96]]}}")));
        root.set("levels", levels);

        SwCongestionMatrix matrix = SwCongestionClient.parse(root);

        assertThat(matrix.levels().get("2")).hasSize(1);
        SwCongestionIndustry industry = matrix.levels().get("2").get(0);
        assertThat(industry.name()).isEqualTo("影视院线");
        assertThat(industry.turnoverRateFQuantile()).hasSize(2);
        assertThat(industry.turnoverRateFQuantile().get(1).value()).isEqualTo(99.74);
    }
}
