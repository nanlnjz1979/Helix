package com.helix.quant.system;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HealthControllerTest {

    private MockMvc mockMvc;

    private TestJdbcOperations jdbcOperations;

    @BeforeEach
    void setUp() {
        jdbcOperations = new TestJdbcOperations();
        mockMvc = MockMvcBuilders.standaloneSetup(
                new HealthController(jdbcOperations.proxy(), "0.1.0"))
                .build();
    }

    @Test
    void liveReturnsUpWithoutCheckingDependencies() throws Exception {
        mockMvc.perform(get("/health/live"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.version").value("0.1.0"));
    }

    @Test
    void readyReturnsUpWhenDatabaseResponds() throws Exception {
        jdbcOperations.result = 1;

        mockMvc.perform(get("/health/ready"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void readyReturnsServiceUnavailableWhenDatabaseFails() throws Exception {
        jdbcOperations.failure = new IllegalStateException("database unavailable");

        mockMvc.perform(get("/health/ready"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("服务依赖暂不可用"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    private static final class TestJdbcOperations {
        private Integer result;
        private RuntimeException failure;

        JdbcOperations proxy() {
            return (JdbcOperations) java.lang.reflect.Proxy.newProxyInstance(
                    JdbcOperations.class.getClassLoader(),
                    new Class<?>[]{JdbcOperations.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("queryForObject")
                                && args != null && args.length >= 2
                                && "SELECT 1".equals(args[0])) {
                            if (failure != null) {
                                throw failure;
                            }
                            return result;
                        }
                        if (method.getReturnType().equals(boolean.class)) return false;
                        if (method.getReturnType().equals(int.class)) return 0;
                        if (method.getReturnType().equals(long.class)) return 0L;
                        return null;
                    });
        }
    }
}
