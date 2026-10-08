package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * PasswordResetRequestRepository 的 JDBC 实现（表 password_reset_requests）。
 * consume 以条件 UPDATE（未用且未过期）保证令牌一次性；findRecentActive 用于按来源限流。
 */
@Repository
public class JdbcPasswordResetRequestRepository implements PasswordResetRequestRepository {
    private static final RowMapper<PasswordResetRequestRecord> MAPPER = (rs, row) ->
            new PasswordResetRequestRecord(
                    rs.getString("id"),
                    rs.getString("user_id"),
                    rs.getString("token_hash"),
                    rs.getObject("expires_at", OffsetDateTime.class),
                    rs.getObject("used_at", OffsetDateTime.class),
                    rs.getString("source_hash"),
                    rs.getObject("created_at", OffsetDateTime.class));

    private final JdbcOperations jdbc;

    public JdbcPasswordResetRequestRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public PasswordResetRequestRecord create(PasswordResetRequestRecord request) {
        jdbc.update("INSERT INTO password_reset_requests "
                        + "(id,user_id,token_hash,expires_at,used_at,source_hash,created_at) "
                        + "VALUES(?,?,?,?,?,?,?)",
                request.id(), request.userId(), request.tokenHash(), request.expiresAt(),
                request.usedAt(), request.sourceHash(), request.createdAt());
        return request;
    }

    @Override
    public Optional<PasswordResetRequestRecord> findByTokenHash(String tokenHash) {
        return jdbc.query("SELECT id,user_id,token_hash,expires_at,used_at,source_hash,created_at "
                        + "FROM password_reset_requests WHERE token_hash=?",
                MAPPER, tokenHash).stream().findFirst();
    }

    @Override
    public Optional<PasswordResetRequestRecord> findRecentActive(String userId, String sourceHash,
                                                                  OffsetDateTime now,
                                                                  OffsetDateTime since) {
        return jdbc.query("SELECT id,user_id,token_hash,expires_at,used_at,source_hash,created_at "
                        + "FROM password_reset_requests "
                        + "WHERE user_id=? AND source_hash=? AND used_at IS NULL "
                        + "AND expires_at > ? AND created_at > ? "
                        + "ORDER BY created_at DESC LIMIT 1",
                MAPPER, userId, sourceHash, now, since).stream().findFirst();
    }

    @Override
    public boolean consume(String id, OffsetDateTime now) {
        return jdbc.update("UPDATE password_reset_requests SET used_at=? "
                        + "WHERE id=? AND used_at IS NULL AND expires_at > ?",
                now, id, now) == 1;
    }
}
