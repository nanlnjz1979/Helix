package com.helix.quant.strategy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 策略编译器装配。
 *
 * <p>根据配置构造 {@link PythonStrategyCompiler}：{@code helix.qwesdk.root} 指定 QWeSDK 根目录，
 * {@code helix.qwesdk.python} 指定解释器（默认 {@code python3}），编译超时固定为 5 秒。</p>
 */
@Configuration
public class StrategyCompilerConfiguration {
    @Bean
    StrategyCompiler strategyCompiler(
            @Value("${helix.qwesdk.root:}") String root,
            @Value("${helix.qwesdk.python:python3}") String python,
            ObjectMapper objectMapper) {
        return new PythonStrategyCompiler(python, PythonStrategyCompiler.resolveRoot(root), objectMapper, Duration.ofSeconds(5));
    }
}
