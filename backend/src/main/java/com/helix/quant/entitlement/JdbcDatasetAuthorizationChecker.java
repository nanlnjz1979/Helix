package com.helix.quant.entitlement;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Service;

/**
 * {@link DatasetAuthorizationChecker} 的 JDBC 实现。
 *
 * <p>授权判定用一条 EXISTS 子查询完成：按数据集+版本匹配 {@code scope='BACKTEST'}、当前处于有效期，
 * 且主体为 PUBLIC、当前 USER 或当前用户所属 CATEGORY 之一。类别编码取自用户有效权益，
 * 无类别时传 null，等价于不匹配 CATEGORY 授权。</p>
 */
@Service
public class JdbcDatasetAuthorizationChecker implements DatasetAuthorizationChecker {
    /** 数据集访问授权判定 SQL：有效期 + 主体（PUBLIC / 当前用户 / 当前用户类别）匹配。 */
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
        // 统一在无权时抛异常，调用方无需自行处理 false
        if (!hasAccess(userId, datasetId, datasetVersion)) {
            throw new DatasetAuthorizationDeniedException(datasetId, datasetVersion);
        }
    }

    @Override
    public boolean hasAccess(String userId, String datasetId, String datasetVersion) {
        // 任一入参为空一律拒绝，避免空值意外匹配授权
        if (userId == null || userId.isBlank() || datasetId == null || datasetId.isBlank()
                || datasetVersion == null || datasetVersion.isBlank()) {
            return false;
        }
        String categoryCode = null;
        // 类别编码用于匹配 subject_type='CATEGORY' 的授权；无类别时为 null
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
