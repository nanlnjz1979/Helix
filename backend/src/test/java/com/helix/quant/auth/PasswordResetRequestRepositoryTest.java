package com.helix.quant.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.time.OffsetDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PasswordResetRequestRepositoryTest {
    private JdbcOperations jdbc;
    private JdbcPasswordResetRequestRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcOperations.class);
        repository = new JdbcPasswordResetRequestRepository(jdbc);
    }

    @Test
    void createsAndFindsResetRequestUsingHashedTokenAndSource() {
        OffsetDateTime expiresAt = OffsetDateTime.parse("2026-08-15T12:15:00Z");
        PasswordResetRequestRecord record = new PasswordResetRequestRecord(
                "prr_1", "usr_1", "token-hash", expiresAt, null, "source-hash",
                OffsetDateTime.parse("2026-08-15T12:00:00Z"));
        when(jdbc.query(anyString(), any(RowMapper.class), eq("token-hash")))
                .thenReturn(java.util.List.of(record));

        assertThat(repository.create(record)).isEqualTo(record);
        assertThat(repository.findByTokenHash("token-hash")).contains(record);
        verify(jdbc).update(contains("INSERT INTO password_reset_requests"), eq("prr_1"), eq("usr_1"),
                eq("token-hash"), eq(expiresAt), isNull(), eq("source-hash"), any(OffsetDateTime.class));
    }

    @Test
    void consumesOnlyUnusedAndUnexpiredRequest() {
        OffsetDateTime now = OffsetDateTime.parse("2026-08-15T12:00:00Z");
        when(jdbc.update(contains("SET used_at=?"), eq(now), eq("prr_1"), eq(now))).thenReturn(1);

        boolean consumed = repository.consume("prr_1", now);

        assertThat(consumed).isTrue();
        verify(jdbc).update(contains("used_at IS NULL"), any(), eq("prr_1"), any());
    }

    @Test
    void findsRecentActiveRequestForDuplicateSuppression() {
        OffsetDateTime now = OffsetDateTime.parse("2026-08-15T12:00:00Z");
        PasswordResetRequestRecord record = new PasswordResetRequestRecord(
                "prr_1", "usr_1", "token-hash", now.plusMinutes(10), null, "source-hash", now);
        when(jdbc.query(anyString(), any(RowMapper.class), eq("usr_1"), eq("source-hash"),
                eq(now), eq(now.minusMinutes(1)))).thenReturn(java.util.List.of(record));

        assertThat(repository.findRecentActive("usr_1", "source-hash", now, now.minusMinutes(1)))
                .contains(record);
        verify(jdbc).query(contains("used_at IS NULL"), any(RowMapper.class),
                eq("usr_1"), eq("source-hash"), eq(now), eq(now.minusMinutes(1)));
    }

    @Test
    void unavailableDeliveryFailsClosed() {
        PasswordResetDelivery delivery = new UnavailablePasswordResetDelivery();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> delivery.deliver(
                        "alice@example.com", "raw-token", OffsetDateTime.parse("2026-08-15T12:15:00Z")))
                .isInstanceOf(PasswordResetDeliveryUnavailableException.class);
    }
}
