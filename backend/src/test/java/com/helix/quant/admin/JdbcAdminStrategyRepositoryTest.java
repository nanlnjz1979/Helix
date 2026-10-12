package com.helix.quant.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcAdminStrategyRepositoryTest {
    @Test
    void findPageAppliesFiltersExcludesDeletedAndUsesStableOrder() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        new JdbcAdminStrategyRepository(jdbc, new ObjectMapper())
                .findPage(new AdminStrategyQuery("codex", "active", "cat_1", 2, 50));

        ArgumentCaptor<String> countSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(countSql.capture(), eq(Long.class), any(Object[].class));
        assertThat(countSql.getValue())
                .contains("s.deleted_at IS NULL")
                .contains("LOWER(s.name) LIKE LOWER(?)")
                .contains("s.status = ?")
                .contains("strategy_category_assignments");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertThat(sql.getValue())
                .contains("LEFT JOIN LATERAL")
                .contains("ORDER BY s.updated_at DESC, s.id DESC LIMIT ? OFFSET ?");
    }

    @Test
    void findPageIncludesDescendantCategoriesWhenRequested() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForList(anyString(), eq(String.class), any(Object[].class)))
                .thenReturn(List.of("cat_1", "cat_1a", "cat_1b"));

        new JdbcAdminStrategyRepository(jdbc, new ObjectMapper())
                .findPage(new AdminStrategyQuery(null, null, "cat_1", true, 1, 50));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertThat(sql.getValue())
                .contains("a.category_id IN (?, ?, ?)")
                .doesNotContain("a.category_id = ?");
    }

    @Test
    void findPageMatchesNothingWhenDescendantRootMissing() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        when(jdbc.queryForList(anyString(), eq(String.class), any(Object[].class))).thenReturn(List.of());

        new JdbcAdminStrategyRepository(jdbc, new ObjectMapper())
                .findPage(new AdminStrategyQuery(null, null, "cat_x", true, 1, 50));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertThat(sql.getValue()).contains("AND FALSE");
    }

    @Test
    void findByIdExcludesSoftDeletedAndReturnsEmpty() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        assertThat(new JdbcAdminStrategyRepository(jdbc, new ObjectMapper()).findById("st_1")).isEmpty();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertThat(sql.getValue()).contains("s.deleted_at IS NULL");
    }

    @Test
    void findPageScopesLatestBacktestToStrategyOwner() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        new JdbcAdminStrategyRepository(jdbc, new ObjectMapper())
                .findPage(new AdminStrategyQuery(null, null, null, 1, 50));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        // 最近回测限定归属：只认策略创建者本人的回测，避免展示他人对 published 版本的运行指标。
        assertThat(sql.getValue()).contains("r.owner_id = s.owner_id");
    }
}
