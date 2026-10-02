package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BacktestReportHtmlTest {
    @Test
    void rendersAReadableReportForTheSampleMetrics() {
        String html = BacktestReportHtml.render("bt_sample", sample(),
                OffsetDateTime.of(2026, 9, 30, 12, 0, 0, 0, ZoneOffset.UTC));

        assertThat(html).contains("回测报告", "结论", "怎么读");
        assertThat(html).contains("130,264.02", "30,264.02", "30.26%", "-4.60%", "38.63%");
        assertThat(html).contains("13.85%", "38.86%", "0.31", "2.43", "8.40", "1406");
        assertThat(html).contains("和基准的同向关系弱");
        assertThat(html).contains("涨的时候跟上的比例不及跌的时候");
        assertThat(html).doesNotContain("0.3068908399547913", "totalReturn", "annualizedVolatility");
    }

    private static Map<String, Object> sample() {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("beta", 0.3068908399547913);
        summary.put("alpha", 0.38861271473735837);
        summary.put("endValue", 130264.01999999979);
        summary.put("totalPnl", 30264.019999999786);
        summary.put("tailRatio", 1.2517950933462598);
        summary.put("upCapture", 0.24726606745177293);
        summary.put("omegaRatio", 1.5012447706532104);
        summary.put("startValue", 100000.0);
        summary.put("tradeCount", 1406);
        summary.put("calmarRatio", 8.403651465046156);
        summary.put("downCapture", 0.4397435660904223);
        summary.put("maxDrawdown", -0.046);
        summary.put("sharpeRatio", 2.4285220617705146);
        summary.put("totalReturn", 0.3026);
        summary.put("downsideRisk", 0.08507351585132986);
        summary.put("excessReturn", 0.2959);
        summary.put("excessSharpe", 0.10867192125212587);
        summary.put("riskFreeRate", 0);
        summary.put("sortinoRatio", 3.9535217522284465);
        summary.put("historicalVaR", -0.012813939904138216);
        summary.put("upDownCapture", 0.5622960436922659);
        summary.put("historicalCvar", -0.01602458687407488);
        summary.put("benchmarkReturn", 0.0068);
        summary.put("returnStability", 0.8181);
        summary.put("annualizedReturn", 0.3863);
        summary.put("annualizationDays", 252);
        summary.put("annualizedVolatility", 0.13849575457905267);
        return summary;
    }
}
