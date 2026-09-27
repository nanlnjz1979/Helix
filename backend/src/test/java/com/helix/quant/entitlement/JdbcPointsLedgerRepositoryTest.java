package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

class JdbcPointsLedgerRepositoryTest {
    @Test
    void locksAccountAndAppendsOneHold() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        JdbcPointsLedgerRepository repository = new JdbcPointsLedgerRepository(jdbc);
        stubAccount(jdbc, account("pts_usr_1", "20", "4", 2));
        doReturn(List.of()).when(jdbc).query(anyString(), any(RowMapper.class), eq("pts_usr_1"), eq("BACKTEST_HOLD:bt_1"));
        doReturn(1).when(jdbc).update(anyString(), any(Object[].class));

        PointsHold hold = repository.hold("usr_1", "bt_1", new BigDecimal("7"));

        assertThat(hold.amount()).isEqualByComparingTo("7");
        assertThat(hold.availableBalance()).isEqualByComparingTo("13");
        assertThat(hold.heldBalance()).isEqualByComparingTo("11");
        verify(jdbc, org.mockito.Mockito.times(2)).update(anyString(), any(Object[].class));
    }

    @Test
    void rejectsInsufficientBalanceWithoutUpdatingAccount() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        JdbcPointsLedgerRepository repository = new JdbcPointsLedgerRepository(jdbc);
        stubAccount(jdbc, account("pts_usr_1", "2", "4", 2));
        doReturn(List.of()).when(jdbc).query(anyString(), any(RowMapper.class), eq("pts_usr_1"), eq("BACKTEST_HOLD:bt_1"));

        assertThatThrownBy(() -> repository.hold("usr_1", "bt_1", new BigDecimal("7")))
                .isInstanceOf(PointsInsufficientException.class);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void settlesActualUsageAndReleasesUnusedHold() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        JdbcPointsLedgerRepository repository = new JdbcPointsLedgerRepository(jdbc);
        ResultSet run = mock(ResultSet.class);
        ResultSet account = account("pts_usr_1", "13", "10", 3);
        try {
            org.mockito.Mockito.when(run.getBigDecimal("quoted_points")).thenReturn(new BigDecimal("10"));
            org.mockito.Mockito.when(run.getBigDecimal("held_points")).thenReturn(new BigDecimal("10"));
        } catch (java.sql.SQLException ignored) {
            throw new AssertionError(ignored);
        }
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            RowMapper<?> mapper = invocation.getArgument(1);
            if (sql.contains("backtest_runs")) return List.of(mapper.mapRow(run, 0));
            if (sql.contains("points_accounts")) return List.of(mapper.mapRow(account, 0));
            return List.of();
        }).when(jdbc).query(anyString(), any(RowMapper.class), any(Object[].class));
        doReturn(1).when(jdbc).update(anyString(), any(Object[].class));

        PointsSettlement settlement = repository.settle("usr_1", "bt_1", new BigDecimal("7"), "backtest_succeeded");

        assertThat(settlement.status()).isEqualTo("SETTLED");
        assertThat(settlement.actualPoints()).isEqualByComparingTo("7");
        assertThat(settlement.releasedPoints()).isEqualByComparingTo("3");
        verify(jdbc, times(4)).update(anyString(), any(Object[].class));
    }

    private static ResultSet account(String id, String available, String held, long version) {
        ResultSet result = mock(ResultSet.class);
        try {
            org.mockito.Mockito.when(result.getString("id")).thenReturn(id);
            org.mockito.Mockito.when(result.getBigDecimal("available_balance")).thenReturn(new BigDecimal(available));
            org.mockito.Mockito.when(result.getBigDecimal("held_balance")).thenReturn(new BigDecimal(held));
            org.mockito.Mockito.when(result.getLong("version")).thenReturn(version);
        } catch (java.sql.SQLException ignored) {
            throw new AssertionError(ignored);
        }
        return result;
    }

    private static void stubAccount(JdbcOperations jdbc, ResultSet result) {
        doAnswer(invocation -> {
            RowMapper<?> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(result, 0));
        }).when(jdbc).query(anyString(), any(RowMapper.class), eq("usr_1"));
    }
}
