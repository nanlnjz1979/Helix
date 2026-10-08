package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * PasswordChangeChallengeRepository 的 JDBC 实现（表 password_change_challenges）。
 * consume 以条件 UPDATE（未消费且未过期）保证一次性；revokeAllForUser 把该用户未消费的挑战批量置为已消费。
 */
@Repository
public class JdbcPasswordChangeChallengeRepository implements PasswordChangeChallengeRepository {
    private final JdbcOperations jdbc;

    public JdbcPasswordChangeChallengeRepository(JdbcOperations jdbc) { this.jdbc = jdbc; }

    @Override
    public PasswordChangeChallengeRecord create(String userId, OffsetDateTime expiresAt) {
        String id = AuthTokenService.newId("pch_");
        OffsetDateTime createdAt = OffsetDateTime.now(java.time.ZoneOffset.UTC);
        jdbc.update("INSERT INTO password_change_challenges(id,user_id,expires_at,created_at) VALUES(?,?,?,?)",
                id, userId, expiresAt, createdAt);
        return new PasswordChangeChallengeRecord(id, userId, expiresAt, null, createdAt);
    }

    @Override
    public Optional<PasswordChangeChallengeRecord> findById(String id) {
        return jdbc.query("SELECT id,user_id,expires_at,consumed_at,created_at FROM password_change_challenges WHERE id=?",
                (rs, row) -> new PasswordChangeChallengeRecord(
                        rs.getString("id"), rs.getString("user_id"),
                        rs.getObject("expires_at", OffsetDateTime.class),
                        rs.getObject("consumed_at", OffsetDateTime.class),
                        rs.getObject("created_at", OffsetDateTime.class)), id).stream().findFirst();
    }

    @Override
    public boolean consume(String id) {
        return jdbc.update("UPDATE password_change_challenges SET consumed_at=CURRENT_TIMESTAMP WHERE id=? AND consumed_at IS NULL AND expires_at>CURRENT_TIMESTAMP", id) == 1;
    }

    @Override
    public void revokeAllForUser(String userId) {
        jdbc.update("UPDATE password_change_challenges SET consumed_at=CURRENT_TIMESTAMP WHERE user_id=? AND consumed_at IS NULL", userId);
    }
}
