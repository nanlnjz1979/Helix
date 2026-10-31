package com.helix.quant.backtest;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** 回测 Watchdog 配置；默认值也写入 application.yml，便于部署侧覆盖。 */
@ConfigurationProperties(prefix = "helix.backtest.watchdog")
public record BacktestWatchdogProperties(boolean enabled, int batchSize,
                                         Duration queuedTimeout,
                                         Duration cancellingTimeout,
                                         Duration activeGrace) {
    public BacktestWatchdogProperties {
        batchSize = Math.max(1, Math.min(batchSize, 1000));
        queuedTimeout = positiveOrDefault(queuedTimeout, Duration.ofMinutes(15));
        cancellingTimeout = positiveOrDefault(cancellingTimeout, Duration.ofMinutes(10));
        activeGrace = positiveOrDefault(activeGrace, Duration.ofMinutes(5));
    }

    private static Duration positiveOrDefault(Duration value, Duration fallback) {
        return value == null || value.isZero() || value.isNegative() ? fallback : value;
    }
}
