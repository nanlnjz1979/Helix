package com.helix.quant.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AdminDatasetServiceContextTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class, AdminDatasetService.class);

    @Test
    void serviceBeanCanBeConstructedBySpring() {
        // 验收意图：数据集管理 Bean 必须能在真实 Spring 构造规则下启动，避免整套 API 因组件初始化失败而退出。
        contextRunner.run(context -> assertThat(context).hasSingleBean(AdminDatasetService.class));
    }

    @Configuration(proxyBeanMethods = false)
    static class TestConfiguration {
        @Bean
        AdminDatasetRepository repository() {
            return mock(AdminDatasetRepository.class);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }
}
