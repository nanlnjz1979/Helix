package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * EmailVerificationRequestRepository 的 JDBC 实现（表 email_verification_requests）。
 * consume 以条件 UPDATE（未用且未过期）保证令牌一次性；findRecentActive 用于按来源限流。
 */
@Repository
public class JdbcEmailVerificationRequestRepository implements EmailVerificationRequestRepository {
    private static final String SELECT = "SELECT id,user_id,token_hash,expires_at,used_at,source_hash,created_at "
            + "FROM email_verification_requests ";
    private final JdbcOperations jdbc;

    public JdbcEmailVerificationRequestRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public EmailVerificationRequestRecord create(EmailVerificationRequestRecord request) {
        jdbc.update("INSERT INTO email_verification_requests "
                        + "(id,user_id,token_hash,expires_at,used_at,source_hash,created_at) VALUES(?,?,?,?,?,?,?)",
                request.id(), request.userId(), request.tokenHash(), request.expiresAt(), request.usedAt(),
                request.sourceHash(), request.createdAt());
        return request;
    }

    @Override
    public Optional<EmailVerificationRequestRecord> findByTokenHash(String tokenHash) {
        return jdbc.query(SELECT + "WHERE token_hash=?", this::map, tokenHash).stream().findFirst();
    }

    @Override
    public Optional<EmailVerificationRequestRecord> findRecentActive(String userId, String sourceHash,
                                                                       OffsetDateTime now, OffsetDateTime since) {
        return jdbc.query(SELECT + "WHERE user_id=? AND source_hash=? AND used_at IS NULL "
                        + "AND expires_at>? AND created_at>=? ORDER BY created_at DESC LIMIT 1",
                this::map, userId, sourceHash, now, since).stream().findFirst();
    }

    @Override
    public boolean consume(String id, OffsetDateTime now) {
        return jdbc.update("UPDATE email_verification_requests SET used_at=? "
                        + "WHERE id=? AND used_at IS NULL AND expires_at>?", now, id, now) == 1;
    }

    private EmailVerificationRequestRecord map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new EmailVerificationRequestRecord(rs.getString("id"), rs.getString("user_id"),
                rs.getString("token_hash"), rs.getObject("expires_at", OffsetDateTime.class),
                rs.getObject("used_at", OffsetDateTime.class), rs.getString("source_hash"),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
