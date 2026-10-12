package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionDeniedException;
import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PointsAdminAdjustmentControllerTest {
    private MockMvc mockMvc;
    private PointsAdminAdjustmentService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(PointsAdminAdjustmentService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new PointsAdminAdjustmentController(service, permissions))
                .setControllerAdvice(new EntitlementExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void createsBatchForAuthorizedAdmin() throws Exception {
        when(service.adjust(eq("admin_1"), eq("batch-1"), any())).thenReturn(batch(false));
        mockMvc.perform(post("/api/v1/admin/points/adjustments")
                        .header("Idempotency-Key", "batch-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"活动补发\",\"items\":[{\"userId\":\"user_1\",\"delta\":100}]}")
                        .principal(authentication("admin_1")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.grantTotal").value(100));
        verify(permissions).requirePermission("admin_1", "ADMIN_POINTS_ADJUST");
    }

    @Test
    void returnsOkForReplay() throws Exception {
        when(service.adjust(any(), any(), any())).thenReturn(batch(true));
        mockMvc.perform(post("/api/v1/admin/points/adjustments")
                        .header("Idempotency-Key", "batch-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"活动补发\",\"items\":[{\"userId\":\"user_1\",\"delta\":100}]}")
                        .principal(authentication("admin_1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));
    }

    @Test
    void listsRecentBatchesWithPerUserOutcome() throws Exception {
        when(service.listRecent(20)).thenReturn(List.of(batch(false)));

        mockMvc.perform(get("/api/v1/admin/points/adjustments").principal(authentication("admin_1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].reason").value("活动补发"))
                .andExpect(jsonPath("$.items[0].items[0].userId").value("user_1"))
                .andExpect(jsonPath("$.items[0].items[0].balanceAfter").value(200));

        verify(permissions).requirePermission("admin_1", "ADMIN_POINTS_ADJUST");
    }

    @Test
    void deniesHistoryWithoutAdjustmentPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_POINTS_ADJUST"))
                .when(permissions).requirePermission("user_1", "ADMIN_POINTS_ADJUST");

        mockMvc.perform(get("/api/v1/admin/points/adjustments").principal(authentication("user_1")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
        verifyNoInteractions(service);
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/admin/points/adjustments")
                        .header("Idempotency-Key", "batch-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"活动补发\",\"items\":[{\"userId\":\"user_1\",\"delta\":100}]}") )
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(permissions, service);
    }

    @Test
    void deniesAdminWithoutAdjustmentPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_POINTS_ADJUST"))
                .when(permissions).requirePermission("user_1", "ADMIN_POINTS_ADJUST");

        mockMvc.perform(post("/api/v1/admin/points/adjustments")
                        .header("Idempotency-Key", "batch-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"活动补发\",\"items\":[{\"userId\":\"user_1\",\"delta\":100}]}")
                        .principal(authentication("user_1")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
        verifyNoInteractions(service);
    }

    @Test
    void mapsInvalidAdjustmentTo422() throws Exception {
        when(service.adjust(any(), any(), any())).thenThrow(new PointsAdminAdjustmentException("用户可用积分不足：user_1"));
        mockMvc.perform(post("/api/v1/admin/points/adjustments")
                        .header("Idempotency-Key", "batch-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"活动补发\",\"items\":[{\"userId\":\"user_1\",\"delta\":-100}]}")
                        .principal(authentication("admin_1")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("POINTS_ADMIN_ADJUSTMENT_INVALID"));
    }

    private static UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_1"), null, List.of());
    }

    private static PointsAdminAdjustmentBatch batch(boolean replayed) {
        return new PointsAdminAdjustmentBatch("padj_1", "admin_1", "batch-1", "活动补发", 1,
                new BigDecimal("100"), BigDecimal.ZERO, OffsetDateTime.parse("2026-08-14T12:00:00Z"), replayed,
                List.of(new PointsAdminAdjustmentBatch.Item("user_1", new BigDecimal("100"), new BigDecimal("200"))));
    }
}
