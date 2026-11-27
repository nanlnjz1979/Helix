package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcOutboxEventRepositoryTest {

    @Test
    void requeuesTheOriginalSubmissionEventInPlace() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        JdbcOutboxEventRepository repository = new JdbcOutboxEventRepository(jdbc, new ObjectMapper());

        assertThat(repository.requeueSubmission("bt_1")).isTrue();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), eq("bt_1"));
        assertThat(sql.getValue())
                .contains("SET status = 'pending', attempts = 0")
                .contains("available_at = CURRENT_TIMESTAMP")
                .contains("published_at = NULL")
                .contains("last_error = NULL")
                .contains("aggregate_type = 'backtest_run'")
                .contains("event_type = 'BACKTEST_SUBMIT_REQUESTED'")
                .contains("status IN ('pending', 'published', 'failed')")
                .doesNotContain("payload_json =")
                .doesNotContain("event_id =");
    }

    @Test
    void reportsMissingOriginalSubmissionEvent() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);

        assertThat(new JdbcOutboxEventRepository(jdbc, new ObjectMapper())
                .requeueSubmission("bt_missing")).isFalse();
    }

    @Test
    void repeatedReplayRequestsUseTheSameIdempotentUpdate() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        JdbcOutboxEventRepository repository = new JdbcOutboxEventRepository(jdbc, new ObjectMapper());

        assertThat(repository.requeueSubmission("bt_1")).isTrue();
        assertThat(repository.requeueSubmission("bt_1")).isTrue();

        verify(jdbc, times(2)).update(anyString(), eq("bt_1"));
    }
}
