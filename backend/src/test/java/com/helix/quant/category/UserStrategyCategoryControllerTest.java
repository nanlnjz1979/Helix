package com.helix.quant.category;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 用户端只读分类接口：只需登录、不需管理员权限；未登录应 401。 */
class UserStrategyCategoryControllerTest {
    private MockMvc mockMvc;
    private StrategyCategoryService service;

    @BeforeEach
    void setUp() {
        service = mock(StrategyCategoryService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new UserStrategyCategoryController(service))
                .setControllerAdvice(new CategoryPolicyExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/strategy-categories"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsVisibleCategoriesForSignedInUser() throws Exception {
        when(service.listVisible()).thenReturn(new StrategyCategoryList(List.of(
                new StrategyCategory("sc_trend", "趋势跟踪", null, null, null, "public", 10,
                        List.of("趋势"), 0L, null, null)), List.of("趋势")));

        mockMvc.perform(get("/api/v1/strategy-categories")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("sc_trend"))
                .andExpect(jsonPath("$.items[0].name").value("趋势跟踪"))
                .andExpect(jsonPath("$.tags[0]").value("趋势"));
    }
}
