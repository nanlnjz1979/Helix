package com.helix.quant.backtest;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 显式注册 Watchdog 构造器绑定属性，避免把配置记录误当作普通组件装配。 */
@Configuration
@EnableConfigurationProperties(BacktestWatchdogProperties.class)
public class BacktestWatchdogConfiguration {
}
