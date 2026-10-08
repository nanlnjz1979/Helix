package com.helix.quant.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

class JdbcSimulatorCatchUpJobRepositoryTest {
    @Test
    void claimNextQualifiesReturningColumnsFromTheUpdatedJob() {
        JdbcOperations jdbc = org.mockito.Mockito.mock(JdbcOperations.class);
        JdbcSimulatorCatchUpJobRepository repository = new JdbcSimulatorCatchUpJobRepository(jdbc, new ObjectMapper());
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<SimulatorCatchUpJobRecord>>any(),
                any(Object[].class))).thenReturn(List.of());

        repository.claimNext("claim_1", Duration.ofSeconds(5));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), org.mockito.ArgumentMatchers.<RowMapper<SimulatorCatchUpJobRecord>>any(),
                any(Object[].class));
        assertThat(sql.getValue()).contains("RETURNING job.id AS id, job.owner_id AS owner_id")
                .doesNotContain("RETURNING id,");
    }

    @Test
    void successProgressUpdateIsGuardedByTheCurrentAdvanceAndIncrementsOnlyInTheSameUpdate() {
        JdbcOperations jdbc = org.mockito.Mockito.mock(JdbcOperations.class);
        JdbcSimulatorCatchUpJobRepository repository = new JdbcSimulatorCatchUpJobRepository(jdbc, new ObjectMapper());
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1, 0);

        int firstCallback = repository.completeAdvance("simadv_1", "RUNNING");
        int replayedCallback = repository.completeAdvance("simadv_1", "RUNNING");

        assertThat(firstCallback).isEqualTo(1);
        assertThat(replayedCallback).isZero();
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).update(sql.capture(), any(Object[].class));
        assertThat(sql.getAllValues()).allSatisfy(statement -> {
            assertThat(statement).contains("completed_days = completed_days + 1");
            assertThat(statement).contains("WHERE status = 'RUNNING' AND current_advance_id = ?");
        });
    }

    @Test
    void failedAdvanceUpdateDoesNotChangeCompletedDays() {
        JdbcOperations jdbc = org.mockito.Mockito.mock(JdbcOperations.class);
        JdbcSimulatorCatchUpJobRepository repository = new JdbcSimulatorCatchUpJobRepository(jdbc, new ObjectMapper());
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        int updated = repository.failAdvance("simadv_failed", "WORKER_FAILED");

        assertThat(updated).isEqualTo(1);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(Object[].class));
        assertThat(sql.getValue()).contains("WHERE status = 'RUNNING' AND current_advance_id = ?");
        assertThat(sql.getValue()).doesNotContain("completed_days = completed_days + 1");
    }
}
