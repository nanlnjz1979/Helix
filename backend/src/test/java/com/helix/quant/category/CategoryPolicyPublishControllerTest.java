package com.helix.quant.category;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import com.helix.quant.entitlement.PermissionDeniedException;
import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CategoryPolicyPublishControllerTest {
    private MockMvc mockMvc;
    private CategoryPolicyPublishService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(CategoryPolicyPublishService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new CategoryPolicyPublishController(service, permissions))
                .setControllerAdvice(new CategoryPolicyExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void createsPublicationForAuthorizedAdmin() throws Exception {
        when(service.publish("usr_admin", "cat_research",
                new CategoryPolicyPublishRequest("pol_v2", "publish-1", "升级权益")))
                .thenReturn(publication(false));

        mockMvc.perform(post("/api/v1/admin/categories/cat_research/policy-publications")
                        .header("Idempotency-Key", "publish-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyVersionId\":\"pol_v2\",\"reason\":\"升级权益\"}")
                        .principal(authentication("usr_admin")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.policyVersionId").value("pol_v2"))
                .andExpect(jsonPath("$.replayed").value(false));
        verify(permissions).requirePermission("usr_admin", "ADMIN_CATEGORY_POLICY_PUBLISH");
    }

    @Test
    void returnsOkForIdempotentReplay() throws Exception {
        when(service.publish(any(), any(), any())).thenReturn(publication(true));

        mockMvc.perform(post("/api/v1/admin/categories/cat_research/policy-publications")
                        .header("Idempotency-Key", "publish-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyVersionId\":\"pol_v2\",\"reason\":\"升级权益\"}")
                        .principal(authentication("usr_admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));
    }

    @Test
    void rejectsPolicyValidation() throws Exception {
        when(service.publish(any(), any(), any())).thenThrow(new CategoryPolicyPublishException("策略版本不属于当前人员类别"));

        mockMvc.perform(post("/api/v1/admin/categories/cat_research/policy-publications")
                        .header("Idempotency-Key", "publish-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyVersionId\":\"pol_other\",\"reason\":\"升级权益\"}")
                        .principal(authentication("usr_admin")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CATEGORY_POLICY_NOT_PUBLISHABLE"));
    }

    @Test
    void deniesAdminWithoutPublishPermission() throws Exception {
        doThrow(new PermissionDeniedException("ADMIN_CATEGORY_POLICY_PUBLISH"))
                .when(permissions).requirePermission("usr_user", "ADMIN_CATEGORY_POLICY_PUBLISH");

        mockMvc.perform(post("/api/v1/admin/categories/cat_research/policy-publications")
                        .header("Idempotency-Key", "publish-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyVersionId\":\"pol_v2\",\"reason\":\"升级权益\"}")
                        .principal(authentication("usr_user")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    private static UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_1"), null, List.of());
    }

    private static CategoryPolicyPublication publication(boolean replayed) {
        return new CategoryPolicyPublication("pub_1", "cat_research", "pol_v2", "pol_v1",
                "usr_admin", "publish-1", "升级权益", "active",
                OffsetDateTime.parse("2026-08-14T12:00:00Z"), replayed);
    }
}
