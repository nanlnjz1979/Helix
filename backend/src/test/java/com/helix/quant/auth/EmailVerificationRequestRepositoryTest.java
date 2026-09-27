package com.helix.quant.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailVerificationRequestRepositoryTest {
    private JdbcOperations jdbc;
    private JdbcEmailVerificationRequestRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcOperations.class);
        repository = new JdbcEmailVerificationRequestRepository(jdbc);
    }

    @Test
    void createsAndFindsByHashedToken() {
        OffsetDateTime expiresAt = OffsetDateTime.parse("2026-08-16T12:15:00Z");
        EmailVerificationRequestRecord record = new EmailVerificationRequestRecord(
                "evr_1", "usr_1", "token-hash", expiresAt, null, "source-hash",
                OffsetDateTime.parse("2026-08-16T12:00:00Z"));
        when(jdbc.query(anyString(), any(RowMapper.class), eq("token-hash")))
                .thenReturn(java.util.List.of(record));

        assertThat(repository.create(record)).isEqualTo(record);
        assertThat(repository.findByTokenHash("token-hash")).contains(record);
        verify(jdbc).update(contains("INSERT INTO email_verification_requests"), eq("evr_1"), eq("usr_1"),
                eq("token-hash"), eq(expiresAt), isNull(), eq("source-hash"), any(OffsetDateTime.class));
    }

    @Test
    void consumesOnlyUnusedAndUnexpiredRequest() {
        OffsetDateTime now = OffsetDateTime.parse("2026-08-16T12:00:00Z");
        when(jdbc.update(contains("SET used_at=?"), eq(now), eq("evr_1"), eq(now))).thenReturn(1);

        assertThat(repository.consume("evr_1", now)).isTrue();
        verify(jdbc).update(contains("used_at IS NULL"), any(), eq("evr_1"), any());
    }
}
