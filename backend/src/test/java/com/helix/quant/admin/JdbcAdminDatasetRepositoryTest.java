package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

class JdbcAdminDatasetRepositoryTest {
    @Test
    void registersDatasetWithOneBoundValuePerInsertPlaceholder() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        AtomicInteger queryCount = new AtomicInteger();
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> queryCount.getAndIncrement() == 0
                        ? List.of()
                        : List.of(summary()));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcAdminDatasetRepository(jdbc).register(new DatasetAdminRequest(
                " dataset ", " v1 ", "sha256:abc", "前复权",
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02"), "ready",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai",
                "available", null, null, true), "admin");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, org.mockito.Mockito.times(2)).update(sql.capture(), arguments.capture());

        String insertSql = sql.getAllValues().get(0);
        assertThat(insertSql.chars().filter(character -> character == '?').count())
                .isEqualTo(arguments.getAllValues().get(0).length);
    }

    @Test
    void publishingDatasetCreatesPublicBacktestAuthorization() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(summary()), List.of(summary()));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcAdminDatasetRepository(jdbc).transition(
                "dataset", "v1", "ready", "质量检查通过", "admin");

        ArgumentCaptor<String> statements = ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(3)).update(statements.capture(), any(Object[].class));
        assertThat(statements.getAllValues().get(1))
                .contains("INSERT INTO dataset_authorizations")
                .contains("'PUBLIC'")
                .contains("'BACKTEST'");
    }

    private static AdminDatasetSummary summary() {
        return new AdminDatasetSummary("dataset", "v1", "sha256:abc", "前复权",
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02"), "ready", "registered",
                "stockdata", "internal", "CN_A_SHARE", "1d", "Asia/Shanghai", "available", null,
                null, true, OffsetDateTime.parse("2026-08-26T00:00:00Z"),
                OffsetDateTime.parse("2026-08-26T00:00:00Z"));
    }
}
