package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class ExecutionGatewayConfigurationTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(
                    TestConfiguration.class,
                    HttpExecutionGatewayClient.class,
                    UnavailableExecutionGatewayClient.class);

    @Test
    void usesFailClosedClientWhenGatewayIsDisabledByDefault() {
        contextRunner
                .withPropertyValues(
                        "helix.execution.gateway.enabled=false",
                        "helix.execution.gateway.base-url=",
                        "helix.execution.gateway.signing-secret=test-secret")
                .run(context -> {
                    assertThat(context).hasSingleBean(UnavailableExecutionGatewayClient.class);
                    assertThat(context).doesNotHaveBean(HttpExecutionGatewayClient.class);
                });
    }

    @Test
    void usesHttpClientOnlyWhenGatewayIsExplicitlyEnabled() {
        contextRunner
                .withPropertyValues(
                        "helix.execution.gateway.enabled=true",
                        "helix.execution.gateway.base-url=http://127.0.0.1:8090/",
                        "helix.execution.gateway.signing-secret=test-secret")
                .run(context -> {
                    assertThat(context).hasSingleBean(HttpExecutionGatewayClient.class);
                    assertThat(context).doesNotHaveBean(UnavailableExecutionGatewayClient.class);
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class TestConfiguration {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }
    }
}
