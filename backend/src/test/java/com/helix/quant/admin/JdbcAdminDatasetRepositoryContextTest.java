package com.helix.quant.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class JdbcAdminDatasetRepositoryContextTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class, JdbcAdminDatasetRepository.class);

    @Test
    void repositoryBeanCanBeConstructedBySpring() {
        // 验收意图：数据集目录持久化组件必须可由 Spring 创建，避免 API 启动时因 Repository 注入失败退出。
        contextRunner.run(context -> assertThat(context).hasSingleBean(JdbcAdminDatasetRepository.class));
    }

    @Configuration(proxyBeanMethods = false)
    static class TestConfiguration {
        @Bean
        JdbcOperations jdbcOperations() {
            return mock(JdbcOperations.class);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }
}
