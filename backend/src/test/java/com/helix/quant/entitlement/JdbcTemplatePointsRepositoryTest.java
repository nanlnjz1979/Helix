package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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
}
