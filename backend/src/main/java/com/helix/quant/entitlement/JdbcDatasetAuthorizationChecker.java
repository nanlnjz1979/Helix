package com.helix.quant.entitlement;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Service;

@Service
public class JdbcDatasetAuthorizationChecker implements DatasetAuthorizationChecker {
    private static final String ACCESS_SQL = """
            SELECT EXISTS (
                SELECT 1
                FROM dataset_authorizations da
                WHERE da.dataset_id = ?
                  AND da.dataset_version = ?
                  AND da.scope = 'BACKTEST'
                  AND da.starts_at <= CURRENT_TIMESTAMP
                  AND (da.expires_at IS NULL OR da.expires_at > CURRENT_TIMESTAMP)
                  AND (
                      da.subject_type = 'PUBLIC'
                      OR (da.subject_type = 'USER' AND da.subject_id = ?)
                      OR (da.subject_type = 'CATEGORY' AND da.subject_id = ?)
                  )
            )
            """;

    private final JdbcOperations jdbc;
    private final EntitlementQueryService entitlementQuery;

    public JdbcDatasetAuthorizationChecker(JdbcOperations jdbc, EntitlementQueryService entitlementQuery) {
        this.jdbc = jdbc;
        this.entitlementQuery = entitlementQuery;
    }

    @Override
    public void requireAccess(String userId, String datasetId, String datasetVersion) {
        if (!hasAccess(userId, datasetId, datasetVersion)) {
            throw new DatasetAuthorizationDeniedException(datasetId, datasetVersion);
        }
    }

    @Override
    public boolean hasAccess(String userId, String datasetId, String datasetVersion) {
        if (userId == null || userId.isBlank() || datasetId == null || datasetId.isBlank()
                || datasetVersion == null || datasetVersion.isBlank()) {
            return false;
        }
        String categoryCode = null;
        EntitlementSummary summary = entitlementQuery.getEntitlements(userId);
        if (summary != null && summary.category() != null) {
            categoryCode = summary.category().code();
        }
        try {
            Boolean allowed = jdbc.queryForObject(ACCESS_SQL, Boolean.class,
                    datasetId, datasetVersion, userId, categoryCode);
            return Boolean.TRUE.equals(allowed);
        } catch (EmptyResultDataAccessException ignored) {
            return false;
        }
    }
}
