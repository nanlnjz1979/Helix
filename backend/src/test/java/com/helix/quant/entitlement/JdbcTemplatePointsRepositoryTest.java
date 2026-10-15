package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class JdbcTemplatePointsRepositoryTest {
    @Test
    void idempotencyLookupIncludesSelfCloneTransactions() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), eq("self-key"), eq("self-key")))
                .thenReturn(List.of());

        new JdbcTemplatePointsRepository(jdbc).findTransferByIdempotency("self-key");

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), eq("self-key"), eq("self-key"));
        assertThat(sql.getValue()).contains("FROM template_clone_transactions")
                .contains("CASE WHEN self_clone THEN 'SELF_CLONE'");
    }

    @Test
    void doesNotInsertSelfCloneAgainWhenTheSameKeyAlreadyExists() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        TemplatePointsOperation existing = new TemplatePointsOperation(
                "tclone_1", "tplv_1", "SELF_CLONE", BigDecimal.ZERO, "self-key", null, null, null);
        when(jdbc.query(anyString(), any(RowMapper.class), eq("self-key"), eq("self-key")))
                .thenReturn(List.of(existing));

        TemplatePointsOperation result = new JdbcTemplatePointsRepository(jdbc)
                .recordSelfClone("author", "tplv_1", "st_1", "self-key");

        assertThat(result).isEqualTo(existing);
        verify(jdbc, never()).update(contains("INSERT INTO template_clone_transactions"), any(Object[].class));
    }

    @Test
    void startsANewPublishFeeRoundWhenThePreviousRoundWasRefunded() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        stubAccount(jdbc);
        // 该版本已经冻结过 1 轮，且这一轮已被退款关掉——即作者「提交 → 撤回 → 再提交」
        when(jdbc.queryForObject(contains("entry_type = 'HOLD'"), eq(Integer.class), eq("acc_1"), eq("tplv_1")))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("entry_type IN ('SETTLE', 'REFUND')"), eq(Integer.class),
                eq("acc_1"), eq("tplv_1"), anyString(), anyString())).thenReturn(1);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcTemplatePointsRepository(jdbc).holdPublishFee("user_1", "tplv_1", new BigDecimal("10"));

        // 必须真的再扣一次款、用带轮次的键，不能复用第一轮那条流水（复用了钱就没冻上）
        var args = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, times(2)).update(anyString(), args.capture());
        Object[] ledgerInsert = args.getAllValues().get(1);
        assertThat(ledgerInsert[0]).isEqualTo("ple_template_hold_tplv_1_2");
        assertThat(ledgerInsert[9]).isEqualTo("TEMPLATE_PUBLISH_HOLD:tplv_1:2");
    }

    @Test
    void keepsTheLegacyLedgerKeyForTheFirstPublishFeeRound() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        stubAccount(jdbc);
        when(jdbc.queryForObject(contains("entry_type = 'HOLD'"), eq(Integer.class), eq("acc_1"), eq("tplv_1")))
                .thenReturn(0);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcTemplatePointsRepository(jdbc).holdPublishFee("user_1", "tplv_1", new BigDecimal("10"));

        // 第 1 轮沿用不带后缀的旧键，否则跟库里已有流水对不上
        var args = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, times(2)).update(anyString(), args.capture());
        Object[] ledgerInsert = args.getAllValues().get(1);
        assertThat(ledgerInsert[0]).isEqualTo("ple_template_hold_tplv_1");
        assertThat(ledgerInsert[9]).isEqualTo("TEMPLATE_PUBLISH_HOLD:tplv_1");
    }

    @Test
    void replaysTheHoldWhileTheCurrentRoundIsStillFrozen() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        stubAccount(jdbc);
        when(jdbc.queryForObject(contains("entry_type = 'HOLD'"), eq(Integer.class), eq("acc_1"), eq("tplv_1")))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("entry_type IN ('SETTLE', 'REFUND')"), eq(Integer.class),
                eq("acc_1"), eq("tplv_1"), anyString(), anyString())).thenReturn(0);
        when(jdbc.query(contains("idempotency_key = ?"), any(RowMapper.class), eq("acc_1"), eq("tplv_1"),
                eq("HOLD"), eq("TEMPLATE_PUBLISH_HOLD:tplv_1"))).thenAnswer(invocation -> {
            RowMapper<?> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(holdRow(), 0));
        });

        TemplatePointsOperation operation = new JdbcTemplatePointsRepository(jdbc)
                .holdPublishFee("user_1", "tplv_1", new BigDecimal("10"));

        // 同一轮内重复提交只是回放，不该再扣一次钱
        assertThat(operation.amount()).isEqualByComparingTo("10");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    /** 桩掉账户加锁查询：可用 100、冻结 0。 */
    private static void stubAccount(JdbcOperations jdbc) {
        when(jdbc.query(contains("FROM points_accounts"), any(RowMapper.class), eq("user_1")))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(accountRow(), 0));
                });
    }

    private static ResultSet accountRow() throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getString("id")).thenReturn("acc_1");
        when(row.getString("user_id")).thenReturn("user_1");
        when(row.getBigDecimal("available_balance")).thenReturn(new BigDecimal("100"));
        when(row.getBigDecimal("held_balance")).thenReturn(BigDecimal.ZERO);
        when(row.getLong("version")).thenReturn(0L);
        return row;
    }

    private static ResultSet holdRow() throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getString("id")).thenReturn("ple_template_hold_tplv_1");
        when(row.getBigDecimal("amount")).thenReturn(new BigDecimal("-10"));
        when(row.getObject("created_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-10-15T00:00:00Z"));
        return row;
    }
}
