package com.helix.quant.category;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.Array;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 策略分类仓库：钉住两处最容易在运行期炸、编译期却看不出来的地方——
 * 递归 CTE 的写法，以及 Postgres {@code text[]} 的读取。
 */
class JdbcStrategyCategoryRepositoryTest {

    @Test
    void walksTheAncestorChainWithARecursiveQuery() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(contains("WITH RECURSIVE chain"), any(RowMapper.class), eq("sc_leaf")))
                .thenReturn(List.of("sc_leaf", "sc_mid", "sc_root"));

        List<String> chain = new JdbcStrategyCategoryRepository(jdbc).findSelfAndAncestorIds("sc_leaf");

        assertEquals(List.of("sc_leaf", "sc_mid", "sc_root"), chain, "应包含自身与全部祖先");
    }

    @Test
    void readsTagsFromAPostgresTextArray() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        Array array = mock(Array.class);
        when(array.getArray()).thenReturn(new String[]{"alpha", "动量"});

        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("id")).thenReturn("sc_1");
        when(rs.getString("name")).thenReturn("动量策略");
        when(rs.getString("visibility")).thenReturn("public");
        when(rs.getInt("sort_order")).thenReturn(0);
        when(rs.getLong("strategy_count")).thenReturn(3L);
        when(rs.getArray("tags")).thenReturn(array);
        when(rs.getObject("created_at", OffsetDateTime.class)).thenReturn(OffsetDateTime.parse("2026-10-01T00:00:00Z"));
        when(rs.getObject("updated_at", OffsetDateTime.class)).thenReturn(OffsetDateTime.parse("2026-10-02T00:00:00Z"));

        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(invocation -> {
            RowMapper<?> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(rs, 0));
        });

        Optional<StrategyCategory> found = new JdbcStrategyCategoryRepository(jdbc).findById("sc_1");

        assertTrue(found.isPresent());
        assertEquals(List.of("alpha", "动量"), found.get().tags());
        assertEquals(3L, found.get().strategyCount());
    }
}
