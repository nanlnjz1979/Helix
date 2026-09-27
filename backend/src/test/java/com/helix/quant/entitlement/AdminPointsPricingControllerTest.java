package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.category.CategoryPolicyPublication;
import com.helix.quant.category.CategoryPolicyPublishRequest;
import com.helix.quant.category.CategoryPolicyPublishService;
import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminPointsPricingControllerTest {
    private MockMvc mockMvc;
    private AdminPointsPricingService service;
    private CategoryPolicyPublishService policyPublishService;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminPointsPricingService.class);
        policyPublishService = mock(CategoryPolicyPublishService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminPointsPricingController(service, permissions, policyPublishService))
                .setControllerAdvice(new EntitlementExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void createsDraftWithAdminPricingPermission() throws Exception {
        AdminPointsPricingVersion version = new AdminPointsPricingVersion(
                "mcpv_2", "cat_strategy_user", 2, "draft",
                new AdminPointsPricingRule(new BigDecimal("5.0000"), new BigDecimal("0.5000"),
                        BigDecimal.ZERO.setScale(4), new BigDecimal("3.0000"), 300),
                OffsetDateTime.parse("2026-08-18T10:00:00Z"), null, false);
        org.mockito.Mockito.when(service.createDraft(
                org.mockito.ArgumentMatchers.eq("usr_admin"),
                org.mockito.ArgumentMatchers.eq("cat_strategy_user"),
                org.mockito.ArgumentMatchers.eq("draft-1"),
                org.mockito.ArgumentMatchers.any(AdminPointsPricingRequest.class)))
                .thenReturn(version);

        mockMvc.perform(post("/api/v1/admin/points/pricing/cat_strategy_user/versions")
                        .header("Idempotency-Key", "draft-1")
                        .contentType("application/json")
                        .content("""
                                {"basePoints":"5.0000","perDateDayPoints":"0.5000",
                                 "perMillionCapitalPoints":"0.0000","minimumPoints":"3.0000",
                                 "quoteTtlSeconds":300,"reason":"调整普通用户价格"}
                                """)
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.policyVersionId").value("mcpv_2"))
                .andExpect(jsonPath("$.status").value("draft"));

        verify(permissions).requirePermission("usr_admin", "ADMIN_POINTS_PRICING_MANAGE");
    }

    @Test
    void rejectsUnauthenticatedCreation() throws Exception {
        mockMvc.perform(post("/api/v1/admin/points/pricing/cat_strategy_user/versions")
                        .header("Idempotency-Key", "draft-1")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void publishesDraftThroughExistingCategoryPolicyService() throws Exception {
        CategoryPolicyPublication publication = new CategoryPolicyPublication(
                "pub_1", "cat_strategy_user", "mcpv_2", "mcpv_1", "usr_admin", "publish-1",
                "发布回测价格", "active", OffsetDateTime.parse("2026-08-18T10:00:00Z"), false);
        org.mockito.Mockito.when(policyPublishService.publish(
                "usr_admin", "cat_strategy_user",
                new CategoryPolicyPublishRequest("mcpv_2", "publish-1", "发布回测价格")))
                .thenReturn(publication);

        mockMvc.perform(post("/api/v1/admin/points/pricing/cat_strategy_user/versions/mcpv_2/publish")
                        .header("Idempotency-Key", "publish-1")
                        .contentType("application/json")
                        .content("{\"reason\":\"发布回测价格\"}")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_admin", "ses_1"), null, List.of())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.policyVersionId").value("mcpv_2"));

        verify(permissions).requirePermission("usr_admin", "ADMIN_POINTS_PRICING_MANAGE");
    }

    @Test
    void injectsThePublishingServiceWhenCreatedBySpring() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(AdminPointsPricingService.class, () -> service);
            context.registerBean(PermissionChecker.class, () -> permissions);
            context.registerBean(CategoryPolicyPublishService.class, () -> policyPublishService);
            context.registerBean(AdminPointsPricingController.class);

            context.refresh();

            assertThat(context.getBean(AdminPointsPricingController.class)).isNotNull();
        }
    }
}
