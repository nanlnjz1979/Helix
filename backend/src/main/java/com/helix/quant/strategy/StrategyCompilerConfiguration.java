package com.helix.quant.strategy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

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
