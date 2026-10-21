package com.helix.quant.backtest;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BacktestLogControllerTest {
    private MockMvc mockMvc;
    private BacktestLogQueryService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(BacktestLogQueryService.class);
        permissions = mock(PermissionChecker.class);
        doNothing().when(permissions).requirePermission(anyString(), anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestLogController(service, true, permissions))
                .setControllerAdvice(new BacktestExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void usesAuthenticatedPrincipalBeforeSpoofableDevelopmentHeader() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(authentication("user-1"));
        when(service.list(eq("bt_1"), eq("user-1"), isNull(), isNull())).thenReturn(page());

        mockMvc.perform(get("/api/v1/backtests/bt_1/logs")
                        .header("X-Helix-User-Id", "spoofed-user"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sequence").value(7))
                .andExpect(jsonPath("$.items[0].level").value("error"))
                .andExpect(jsonPath("$.items[0].message").value("执行失败"))
                .andExpect(jsonPath("$.page.hasNext").value(false));

        verify(permissions).requirePermission("user-1", "BACKTEST_READ");
        verify(service).list("bt_1", "user-1", null, null);
    }

    @Test
    void resolvesDevelopmentHeaderWhenEnabled() throws Exception {
        when(service.list("bt_1", "user-1", "5", 25)).thenReturn(page());

        mockMvc.perform(get("/api/v1/backtests/bt_1/logs")
                        .header("X-Helix-User-Id", "user-1")
                        .param("cursor", "5")
                        .param("limit", "25"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sequence").value(7));

        // 开发态用户头要原样传给 service，游标和上限也不能被丢掉。
        verify(service).list("bt_1", "user-1", "5", 25);
        verify(permissions).requirePermission("user-1", "BACKTEST_READ");
    }

    @Test
    void rejectsMissingAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/backtests/bt_1/logs"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(service, permissions);
    }

    @Test
    void returnsBadRequestForInvalidLimit() throws Exception {
        when(service.list("bt_1", "user-1", null, 201))
                .thenThrow(new BacktestValidationException("limit 必须在 1 到 200 之间"));

        mockMvc.perform(get("/api/v1/backtests/bt_1/logs")
                        .header("X-Helix-User-Id", "user-1")
                        .param("limit", "201"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("limit 必须在 1 到 200 之间"));
    }

    @Test
    void returnsNotFoundWhenServiceCannotFindOwnedRun() throws Exception {
        when(service.list("bt_1", "user-1", null, null)).thenThrow(new BacktestNotFoundException("bt_1"));

        mockMvc.perform(get("/api/v1/backtests/bt_1/logs")
                        .header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private BacktestLogPage page() {
        return new BacktestLogPage(
                List.of(new BacktestLogEntry(7, OffsetDateTime.parse("2026-08-15T10:00:00Z"),
                        "error", "execute", "执行失败")),
                new com.helix.quant.strategy.PageInfo(null, false, 50, 1));
    }

    private UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses-1"), null, List.of());
    }
}
