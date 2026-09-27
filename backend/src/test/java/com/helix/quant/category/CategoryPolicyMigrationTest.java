package com.helix.quant.category;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

class CategoryPolicyMigrationTest {
    @Test
    void definesImmutableCategoryPolicyPublicationHistory() throws Exception {
        String migration = new String(
                getClass().getResourceAsStream("/db/migration/V020__category_policy_publications.sql").readAllBytes(),
                StandardCharsets.UTF_8);

        assertTrue(migration.contains("CREATE TABLE IF NOT EXISTS member_category_policy_publications"));
        assertTrue(migration.contains("REFERENCES member_categories(id)"));
        assertTrue(migration.contains("REFERENCES member_category_policy_versions(id)"));
        assertTrue(migration.contains("idempotency_key"));
        assertTrue(migration.contains("UNIQUE (category_id, policy_version_id, idempotency_key)"));
        assertTrue(migration.contains("CREATE INDEX IF NOT EXISTS ix_category_policy_publications_latest"));
    }
}
