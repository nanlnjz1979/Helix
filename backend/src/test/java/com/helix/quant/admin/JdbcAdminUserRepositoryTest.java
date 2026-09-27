package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcAdminUserRepositoryTest {
    @Test
    void clearsMfaMaterialAndRevokesOnlyActiveSessions() {
        JdbcOperations jdbc = mock(JdbcOperations.class);

        int revoked = new JdbcAdminUserRepository(jdbc).resetMfa("usr_2", "lost authenticator");

        assertEquals(0, revoked);
        var updates = org.mockito.Mockito.mockingDetails(jdbc).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("update"))
                .map(invocation -> invocation.getArgument(0, String.class))
                .toList();
        assertEquals(3, updates.size());
        assertTrue(updates.get(0).contains("DELETE FROM mfa_recovery_codes"));
        assertTrue(updates.get(1).contains("DELETE FROM user_mfa"));
        assertTrue(updates.get(2).contains("UPDATE sessions SET revoked_at"));
        assertTrue(updates.get(2).contains("revoked_reason = ?"));
    }

    @Test
    void groupsDisabledMfaFilterWithTheUserPredicate() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), any(Object[].class)))
                .thenReturn(List.of());

        new JdbcAdminUserRepository(jdbc).findPage(
                new AdminUserQuery(null, null, null, "disabled", null, 50));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(org.springframework.jdbc.core.RowMapper.class), any(Object[].class));
        assertTrue(sql.getValue().contains("AND (NOT EXISTS (SELECT 1 FROM user_mfa"));
        assertTrue(sql.getValue().contains("WHERE 1 = 1 AND (NOT EXISTS"));
    }

    @Test
    void mapsSummaryRowsAndBuildsTheStableNextPageCursor() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet row = summaryRow("usr_1", "one@example.com", "active", "ADMIN", true);
        ResultSet nextRow = summaryRow("usr_0", "zero@example.com", "active", "USER", false);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0), mapper.mapRow(nextRow, 1));
                });

        AdminUserPage page = new JdbcAdminUserRepository(jdbc).findPage(
                new AdminUserQuery(null, null, null, "enabled", null, 1));

        assertEquals(1, page.items().size());
        assertEquals("usr_1", page.items().get(0).id());
        assertEquals("ADMIN", page.items().get(0).role());
        assertTrue(page.items().get(0).mfaEnabled());
        assertTrue(page.page().hasNext());
        verify(jdbc).query(contains("ORDER BY u.created_at DESC, u.id DESC LIMIT ?"),
                any(RowMapper.class), any(Object[].class));
    }

    @Test
    void mapsUserDetailDevicesAndRecentAuditsWithoutSensitiveColumns() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet summary = summaryRow("usr_2", "two@example.com", "disabled", "USER", false);
        ResultSet device = mock(ResultSet.class);
        when(device.getString("id")).thenReturn("dev_1");
        when(device.getString("platform")).thenReturn("WEB");
        when(device.getString("app_version")).thenReturn("1.2.3");
        when(device.getObject("registered_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-08-15T00:00:00Z"));
        when(device.getObject("updated_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-08-16T00:00:00Z"));
        ResultSet audit = mock(ResultSet.class);
        when(audit.getString("action")).thenReturn("LOGIN");
        when(audit.getString("outcome")).thenReturn("SUCCESS");
        when(audit.getObject("occurred_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-08-16T00:00:00Z"));
        when(audit.getString("reason")).thenReturn(null);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    RowMapper<?> mapper = invocation.getArgument(1);
                    if (sql.contains("FROM users u WHERE u.id")) return List.of(mapper.mapRow(summary, 0));
                    if (sql.contains("FROM devices")) return List.of(mapper.mapRow(device, 0));
                    if (sql.contains("FROM audit_logs")) return List.of(mapper.mapRow(audit, 0));
                    throw new AssertionError("unexpected query: " + sql);
                });

        Optional<AdminUserDetail> result = new JdbcAdminUserRepository(jdbc).findDetail("usr_2");

        assertTrue(result.isPresent());
        assertEquals("dev_1", result.orElseThrow().devices().get(0).deviceId());
        assertEquals("LOGIN", result.orElseThrow().recentAudits().get(0).action());
    }

    @Test
    void rejectsMalformedCursorBeforeIssuingSql() {
        JdbcOperations jdbc = mock(JdbcOperations.class);

        assertThrows(AdminUserValidationException.class, () -> new JdbcAdminUserRepository(jdbc).findPage(
                new AdminUserQuery(null, null, null, null, "not-base64", 50)));

        verify(jdbc, org.mockito.Mockito.never()).query(anyString(), any(RowMapper.class), any(Object[].class));
    }

    private static ResultSet summaryRow(String id, String email, String status, String role, boolean mfa)
            throws Exception {
        ResultSet row = mock(ResultSet.class);
        OffsetDateTime created = OffsetDateTime.parse("2026-08-15T00:00:00Z");
        when(row.getString("id")).thenReturn(id);
        when(row.getString("email")).thenReturn(email);
        when(row.getString("status")).thenReturn(status);
        when(row.getString("role")).thenReturn(role);
        when(row.getBoolean("mfa_enabled")).thenReturn(mfa);
        when(row.getLong("active_session_count")).thenReturn(2L);
        when(row.getObject("created_at", OffsetDateTime.class)).thenReturn(created);
        when(row.getObject("last_active_at", OffsetDateTime.class)).thenReturn(created);
        return row;
    }
}
