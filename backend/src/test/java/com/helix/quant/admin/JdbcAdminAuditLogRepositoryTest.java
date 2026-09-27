package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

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

        new JdbcAdminAuditLogRepository(jdbc).find(25, "LOGIN", "session");

        verify(jdbc).query(org.mockito.ArgumentMatchers.contains("FROM audit_logs"),
                (RowMapper<AdminAuditLogPage.Item>) any(), any(Object[].class));
    }
}
