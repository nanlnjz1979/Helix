package com.helix.quant.template;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplateMarketplaceMigrationTest {
    @Test
    void repairsMissingDefaultTemplatePolicyForDatabasesThatAlreadyAppliedV037() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V038__repair_template_marketplace_policy.sql")) {
            assertThat(input).as("V038 migration").isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(sql)
                    .contains("INSERT INTO template_policy_versions")
                    .contains("tpl_policy_default")
                    .contains("ON CONFLICT (version_no) DO NOTHING");
        }
    }

    @Test
    void definesMarketplaceTablesForeignKeysAndIdempotencyConstraints() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V037__template_marketplace_points.sql")) {
            assertThat(input).as("V037 migration").isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(sql)
                    .contains("CREATE TABLE IF NOT EXISTS template_types")
                    .contains("CREATE TABLE IF NOT EXISTS template_policy_versions")
                    .contains("CREATE TABLE IF NOT EXISTS template_review_submissions")
                    .contains("CREATE TABLE IF NOT EXISTS template_clone_transactions")
                    .contains("CREATE TABLE IF NOT EXISTS points_transfer_transactions")
                    .contains("PRIMARY KEY")
                    .contains("REFERENCES template_versions(id)")
                    .contains("REFERENCES users(id)")
                    .contains("REFERENCES points_accounts(id)")
                    .contains("UNIQUE (template_version_id)")
                    .contains("UNIQUE (idempotency_key)");
        }
    }

    @Test
    void declaresPriceBoundsReviewStatusesTransferTypesAndImmutableVersionFields() throws Exception {
        try (var input = getClass().getResourceAsStream("/db/migration/V037__template_marketplace_points.sql")) {
            assertThat(input).isNotNull();
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(sql)
                    .contains("ADD COLUMN IF NOT EXISTS type_id")
                    .contains("ADD COLUMN IF NOT EXISTS tags")
                    .contains("ADD COLUMN IF NOT EXISTS clone_price_points")
                    .contains("ADD COLUMN IF NOT EXISTS publish_fee_points")
                    .contains("ADD COLUMN IF NOT EXISTS policy_version_id")
                    .contains("ADD COLUMN IF NOT EXISTS review_status")
                    .contains("CHECK (clone_price_points >= 0)")
                    .contains("CHECK (clone_price_min >= 0)")
                    .contains("CHECK (clone_price_max >= clone_price_min)")
                    .contains("'draft'")
                    .contains("'reviewing'")
                    .contains("'published'")
                    .contains("'rejected'")
                    .contains("'offline'")
                    .contains("'TRANSFER_OUT'")
                    .contains("'TRANSFER_IN'");
        }
    }

    @Test
    void exposesExactTemplateStatusesAsStableValues() {
        assertThat(Arrays.stream(TemplateStatus.values()).map(TemplateStatus::value).toList())
                .containsExactly("draft", "reviewing", "published", "rejected", "offline");
    }

    @Test
    void exposesSafeImmutableTemplateMetadataAndPolicyRecords() {
        TemplateSubmission submission = new TemplateSubmission(
                "submission-1",
                "template-1",
                "version-1",
                TemplateStatus.REVIEWING,
                new BigDecimal("12.5000"),
                "sha256:report",
                "Looks good",
                Instant.parse("2026-08-16T00:00:00Z"),
                null);
        TemplatePolicy policy = new TemplatePolicy(
                3,
                new BigDecimal("12.5000"),
                new BigDecimal("0"),
                new BigDecimal("1000"),
                8,
                32,
                "published",
                Instant.parse("2026-08-16T00:00:00Z"));
        TemplateType type = new TemplateType("type-1", "momentum", "Momentum", "Trend strategies", "active", 10);

        assertThat(submission.templateVersionId()).isEqualTo("version-1");
        assertThat(submission.publishFeePoints()).isEqualByComparingTo("12.5000");
        assertThat(policy.clonePriceMax()).isEqualByComparingTo("1000");
        assertThat(type.code()).isEqualTo("momentum");
        assertThat(TemplateSubmission.class.isRecord()).isTrue();
        assertThat(TemplatePolicy.class.isRecord()).isTrue();
        assertThat(TemplateType.class.isRecord()).isTrue();
    }

    @Test
    void rejectsInvalidPolicyPriceBounds() {
        assertThatThrownBy(() -> new TemplatePolicy(
                1,
                new BigDecimal("-1"),
                new BigDecimal("20"),
                new BigDecimal("10"),
                8,
                32,
                "draft",
                Instant.parse("2026-08-16T00:00:00Z")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
