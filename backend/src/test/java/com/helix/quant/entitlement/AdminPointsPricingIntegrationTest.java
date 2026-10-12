package com.helix.quant.entitlement;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.category.CategoryPolicyPublication;
import com.helix.quant.category.CategoryPolicyPublishRepository;
import com.helix.quant.category.CategoryPolicyPublishService;
import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminPointsPricingIntegrationTest {
    private static final String CATEGORY_ID = "cat_strategy_user";
    private static final String CURRENT_POLICY_ID = "mcpv_1";

    private InMemoryPricingRepository pricingRepository;
    private InMemoryPublishRepository publishRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        pricingRepository = new InMemoryPricingRepository();
        publishRepository = new InMemoryPublishRepository();
        PermissionChecker permissions = mock(PermissionChecker.class);
        AdminPointsPricingController controller = new AdminPointsPricingController(
                new AdminPointsPricingService(pricingRepository), permissions,
                new CategoryPolicyPublishService(publishRepository));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new EntitlementExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void keepsDraftOutOfCurrentPolicyAndPublishesIdempotently() throws Exception {
        var principal = new UsernamePasswordAuthenticationToken(
                new AuthPrincipal("usr_admin", "ses_1"), null, List.of());

        mockMvc.perform(post("/api/v1/admin/points/pricing/{categoryId}/versions", CATEGORY_ID)
                        .header("Idempotency-Key", "draft-1")
                        .contentType("application/json")
                        .content("""
                                {"basePoints":"5.0000","perDateDayPoints":"0.5000",
                                 "perMillionCapitalPoints":"0.0000","minimumPoints":"3.0000",
                                 "quoteTtlSeconds":300,"reason":"调整普通用户价格"}
                                """)
                        .principal(principal))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.policyVersionId").value("mcpv_2"));

        assertThat(pricingRepository.currentPolicyVersionId()).isEqualTo(CURRENT_POLICY_ID);

        mockMvc.perform(post("/api/v1/admin/points/pricing/{categoryId}/versions/{policyVersionId}/publish",
                        CATEGORY_ID, "mcpv_2")
                        .header("Idempotency-Key", "publish-1")
                        .contentType("application/json")
                        .content("{\"reason\":\"发布普通用户价格\"}")
                        .principal(principal))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.policyVersionId").value("mcpv_2"));

        mockMvc.perform(post("/api/v1/admin/points/pricing/{categoryId}/versions/{policyVersionId}/publish",
                        CATEGORY_ID, "mcpv_2")
                        .header("Idempotency-Key", "publish-1")
                        .contentType("application/json")
                        .content("{\"reason\":\"发布普通用户价格\"}")
                        .principal(principal))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));

        assertThat(publishRepository.currentPolicyVersionId()).isEqualTo("mcpv_2");
        assertThat(publishRepository.publications()).hasSize(1);
    }

    private static final class InMemoryPricingRepository implements AdminPointsPricingRepository {
        private final Map<String, AdminPointsPricingVersion> drafts = new LinkedHashMap<>();
        private final AdminPointsPricingVersion current = new AdminPointsPricingVersion(
                CURRENT_POLICY_ID, CATEGORY_ID, 1, "published",
                new AdminPointsPricingRule(new BigDecimal("1.0000"), BigDecimal.ZERO.setScale(4),
                        BigDecimal.ZERO.setScale(4), new BigDecimal("1.0000"), 300),
                OffsetDateTime.parse("2026-08-18T10:00:00Z"),
                OffsetDateTime.parse("2026-08-18T10:00:00Z"), false);

        @Override
        public List<AdminPointsPricingSummary> findAll() {
            return List.of(find(CATEGORY_ID));
        }

        @Override
        public AdminPointsPricingSummary find(String categoryId) {
            return new AdminPointsPricingSummary(CATEGORY_ID, "STRATEGY_USER", "普通用户", current,
                    new ArrayList<>(drafts.values()), List.of(current));
        }

        @Override
        public Optional<AdminPointsPricingVersion> findByIdempotency(String categoryId, String idempotencyKey) {
            return Optional.ofNullable(drafts.get(idempotencyKey));
        }

        @Override
        public AdminPointsPricingVersion createDraft(String actorId, String categoryId, String idempotencyKey,
                                                     String reason, AdminPointsPricingRule rule) {
            AdminPointsPricingVersion version = new AdminPointsPricingVersion(
                    "mcpv_2", categoryId, 2, "draft", rule,
                    OffsetDateTime.parse("2026-08-19T00:00:00Z"), null, false);
            drafts.put(idempotencyKey, version);
            return version;
        }

        String currentPolicyVersionId() {
            return current.policyVersionId();
        }
    }

    private static final class InMemoryPublishRepository implements CategoryPolicyPublishRepository {
        private final Map<String, CategoryPolicyPublication> publications = new LinkedHashMap<>();
        private String currentPolicyVersionId = CURRENT_POLICY_ID;

        @Override
        public Optional<CategoryPolicyPublication> findByIdempotency(String categoryId, String policyVersionId,
                                                                      String idempotencyKey) {
            return Optional.ofNullable(publications.get(idempotencyKey));
        }

        @Override
        public CategoryPolicyPublication publish(String actorId, String categoryId, String policyVersionId,
                                                 String idempotencyKey, String reason) {
            CategoryPolicyPublication publication = new CategoryPolicyPublication(
                    "pub_1", categoryId, policyVersionId, currentPolicyVersionId, actorId, idempotencyKey,
                    reason, "active", OffsetDateTime.parse("2026-08-19T00:00:00Z"), false);
            publications.put(idempotencyKey, publication);
            currentPolicyVersionId = policyVersionId;
            return publication;
        }

        String currentPolicyVersionId() {
            return currentPolicyVersionId;
        }

        List<CategoryPolicyPublication> publications() {
            return List.copyOf(publications.values());
        }
    }
}
