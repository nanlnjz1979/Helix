package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * MfaRepository 的 JDBC 实现（表 user_mfa、mfa_recovery_codes、mfa_challenges）。
 * 恢复码与挑战的消费、限次均以条件 UPDATE 原子完成；enable 会先清空旧恢复码再写入新一批。
 */
@Repository
public class JdbcMfaRepository implements MfaRepository {
    private final JdbcOperations jdbc;

    public JdbcMfaRepository(JdbcOperations jdbc) { this.jdbc = jdbc; }

    @Override
    public Optional<MfaRecord> findByUserId(String userId) {
        return jdbc.query("SELECT user_id,status,secret_ciphertext,setup_expires_at,enabled_at,created_at,updated_at " +
                        "FROM user_mfa WHERE user_id=?", this::mapMfa, userId).stream().findFirst();
    }

    @Override
    public MfaRecord replacePendingSetup(String userId, String ciphertext, OffsetDateTime expiresAt) {
        jdbc.update("INSERT INTO user_mfa(user_id,status,secret_ciphertext,setup_expires_at,enabled_at) " +
                        "VALUES (?, 'pending', ?, ?, NULL) ON CONFLICT (user_id) DO UPDATE SET " +
                        "status='pending', secret_ciphertext=EXCLUDED.secret_ciphertext, " +
                        "setup_expires_at=EXCLUDED.setup_expires_at, enabled_at=NULL, updated_at=CURRENT_TIMESTAMP",
                userId, ciphertext, expiresAt);
        return findByUserId(userId).orElseThrow();
    }

    @Override
    public void enable(String userId, OffsetDateTime enabledAt, List<String> codeHashes) {
        jdbc.update("UPDATE user_mfa SET status='enabled', setup_expires_at=NULL, enabled_at=?, updated_at=CURRENT_TIMESTAMP " +
                        "WHERE user_id=? AND status='pending'", enabledAt, userId);
        jdbc.update("DELETE FROM mfa_recovery_codes WHERE user_id=?", userId);
        for (String codeHash : codeHashes) {
            jdbc.update("INSERT INTO mfa_recovery_codes(id,user_id,code_hash) VALUES(?,?,?)",
                    AuthTokenService.newId("mrc_"), userId, codeHash);
        }
    }

    @Override
    public List<MfaRecoveryCodeRecord> findUnusedRecoveryCodes(String userId) {
        return jdbc.query("SELECT id,user_id,code_hash,used_at,created_at FROM mfa_recovery_codes " +
                        "WHERE user_id=? AND used_at IS NULL ORDER BY created_at", this::mapRecovery, userId);
    }

    @Override
    public boolean consumeRecoveryCode(String recoveryCodeId) {
        return jdbc.update("UPDATE mfa_recovery_codes SET used_at=CURRENT_TIMESTAMP " +
                        "WHERE id=? AND used_at IS NULL", recoveryCodeId) == 1;
    }

    @Override
    public boolean consumeRecoveryCode(String userId, String codeHash) {
        return jdbc.update("UPDATE mfa_recovery_codes SET used_at=CURRENT_TIMESTAMP " +
                        "WHERE user_id=? AND code_hash=? AND used_at IS NULL", userId, codeHash) == 1;
    }

    @Override
    public void disable(String userId) {
        jdbc.update("DELETE FROM mfa_recovery_codes WHERE user_id=?", userId);
        jdbc.update("DELETE FROM user_mfa WHERE user_id=?", userId);
    }

    @Override
    public MfaChallengeRecord createChallenge(String userId, OffsetDateTime expiresAt) {
        String id = AuthTokenService.newId("mfc_");
        jdbc.update("INSERT INTO mfa_challenges(id,user_id,expires_at) VALUES(?,?,?)", id, userId, expiresAt);
        return findChallenge(id).orElseThrow();
    }

    @Override
    public Optional<MfaChallengeRecord> findChallenge(String challengeId) {
        return jdbc.query("SELECT id,user_id,expires_at,attempt_count,consumed_at,created_at " +
                        "FROM mfa_challenges WHERE id=?", this::mapChallenge, challengeId).stream().findFirst();
    }

    @Override
    public boolean incrementChallengeAttempt(String challengeId) {
        return jdbc.update("UPDATE mfa_challenges SET attempt_count=attempt_count+1 " +
                        "WHERE id=? AND consumed_at IS NULL AND attempt_count < 5 AND expires_at > CURRENT_TIMESTAMP",
                challengeId) == 1;
    }

    @Override
    public boolean consumeChallenge(String challengeId) {
        return jdbc.update("UPDATE mfa_challenges SET consumed_at=CURRENT_TIMESTAMP " +
                        "WHERE id=? AND consumed_at IS NULL AND attempt_count < 5 AND expires_at > CURRENT_TIMESTAMP",
                challengeId) == 1;
    }

    private MfaRecord mapMfa(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new MfaRecord(rs.getString("user_id"), rs.getString("status"),
                rs.getString("secret_ciphertext"), rs.getObject("setup_expires_at", OffsetDateTime.class),
                rs.getObject("enabled_at", OffsetDateTime.class), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class));
    }

    private MfaRecoveryCodeRecord mapRecovery(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new MfaRecoveryCodeRecord(rs.getString("id"), rs.getString("user_id"),
                rs.getString("code_hash"), rs.getObject("used_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private MfaChallengeRecord mapChallenge(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new MfaChallengeRecord(rs.getString("id"), rs.getString("user_id"),
                rs.getObject("expires_at", OffsetDateTime.class), rs.getInt("attempt_count"),
                rs.getObject("consumed_at", OffsetDateTime.class), rs.getObject("created_at", OffsetDateTime.class));
    }
}
