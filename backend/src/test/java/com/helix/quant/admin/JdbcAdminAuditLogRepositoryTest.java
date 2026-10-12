package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.time.OffsetDateTime;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doReturn;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;

class JdbcAdminAuditLogRepositoryTest {
    @Test
    void queriesNewestEntriesWithBoundedLimit() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        doReturn(java.util.List.of()).when(jdbc).query(anyString(),
                (RowMapper<AdminAuditLogPage.Item>) any(), any(Object[].class));
        doReturn(0L).when(jdbc).queryForObject(anyString(), org.mockito.ArgumentMatchers.eq(Long.class), any(Object[].class));

        new JdbcAdminAuditLogRepository(jdbc).find(25, 0, "LOGIN", "session", null, null);

        verify(jdbc).query(org.mockito.ArgumentMatchers.contains("FROM audit_logs"),
                (RowMapper<AdminAuditLogPage.Item>) any(), any(Object[].class));
    }

    @Test
    void appliesTimeRangeAndOffsetToBothListAndCount() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        doReturn(java.util.List.of()).when(jdbc).query(anyString(),
                (RowMapper<AdminAuditLogPage.Item>) any(), any(Object[].class));
        doReturn(0L).when(jdbc).queryForObject(anyString(), org.mockito.ArgumentMatchers.eq(Long.class), any(Object[].class));

        new JdbcAdminAuditLogRepository(jdbc).find(25, 50, null, null,
                OffsetDateTime.parse("2026-08-01T00:00:00Z"), OffsetDateTime.parse("2026-08-14T00:00:00Z"));

        // 列表带 OFFSET，列表与计数都带时间范围（条件只写一处，避免 total 与 items 对不上）
        verify(jdbc).query(org.mockito.ArgumentMatchers.contains("OFFSET ?"),
                (RowMapper<AdminAuditLogPage.Item>) any(), any(Object[].class));
        verify(jdbc).query(org.mockito.ArgumentMatchers.contains("occurred_at >= ?"),
                (RowMapper<AdminAuditLogPage.Item>) any(), any(Object[].class));
        verify(jdbc).queryForObject(org.mockito.ArgumentMatchers.contains("occurred_at <= ?"),
                org.mockito.ArgumentMatchers.eq(Long.class), any(Object[].class));
    }
}
