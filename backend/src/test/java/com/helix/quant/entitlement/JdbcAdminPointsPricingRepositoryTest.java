package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class JdbcAdminPointsPricingRepositoryTest {
    @Test
    void excludesPreviouslyPublishedVersionsFromDrafts() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet category = mock(ResultSet.class);
        ResultSet current = policy("mcpv_2", 2);
        org.mockito.Mockito.when(category.getString("id")).thenReturn("cat_strategy_user");
        org.mockito.Mockito.when(category.getString("code")).thenReturn("STRATEGY_USER");
        org.mockito.Mockito.when(category.getString("name")).thenReturn("普通用户");
        AtomicReference<String> draftsQuery = new AtomicReference<>();

        doAnswer(invocation -> {
            RowMapper<?> mapper = invocation.getArgument(1);
            return mapper.mapRow(category, 0);
        }).when(jdbc).queryForObject(anyString(), any(RowMapper.class), eq("cat_strategy_user"));
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            RowMapper<?> mapper = invocation.getArgument(1);
            if (sql.contains("ON p.category_id = mc.id")) {
                draftsQuery.set(sql);
                return List.of();
            }
            return List.of(mapper.mapRow(current, 0));
        }).when(jdbc).query(anyString(), any(RowMapper.class), eq("cat_strategy_user"));

        AdminPointsPricingSummary summary = new JdbcAdminPointsPricingRepository(jdbc).find("cat_strategy_user");

        assertThat(summary.current().policyVersionId()).isEqualTo("mcpv_2");
        assertThat(summary.drafts()).isEmpty();
        assertThat(draftsQuery.get()).contains("p.effective_at IS NULL");
    }

    private static ResultSet policy(String id, int versionNo) throws Exception {
        ResultSet result = mock(ResultSet.class);
        org.mockito.Mockito.when(result.getString("id")).thenReturn(id);
        org.mockito.Mockito.when(result.getString("category_id")).thenReturn("cat_strategy_user");
        org.mockito.Mockito.when(result.getInt("version_no")).thenReturn(versionNo);
        org.mockito.Mockito.when(result.getString("pricing_definition")).thenReturn("""
                {"basePoints":"1.0000","perDateDayPoints":"0.0000",
                 "perMillionCapitalPoints":"0.0000","minimumPoints":"1.0000","quoteTtlSeconds":300}
                """);
        org.mockito.Mockito.when(result.getObject("created_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-08-19T00:00:00Z"));
        org.mockito.Mockito.when(result.getObject("effective_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-08-19T00:00:00Z"));
        return result;
    }
}
