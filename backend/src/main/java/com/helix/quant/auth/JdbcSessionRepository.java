package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.List;

/**
 * SessionRepository 的 JDBC 实现（表 sessions）。
 * 撤销采用「置 revoked_at」而非物理删除；查询有效会话时以 revoked_at IS NULL 且未过期为准。
 */
@Repository
public class JdbcSessionRepository implements SessionRepository {
    private final JdbcOperations jdbc;
    public JdbcSessionRepository(JdbcOperations jdbc) { this.jdbc = jdbc; }
    public SessionRecord insert(SessionRecord s) { jdbc.update("INSERT INTO sessions(id,user_id,refresh_token_hash,expires_at,created_at) VALUES(?,?,?,?,?)", s.id(),s.userId(),s.refreshTokenHash(),s.expiresAt(),s.createdAt()); return s; }
    public Optional<SessionRecord> findById(String id) { return jdbc.query("SELECT id,user_id,refresh_token_hash,expires_at,revoked_at,created_at FROM sessions WHERE id=?", this::map, id).stream().findFirst(); }
    public List<SessionRecord> findActiveByUserId(String userId, OffsetDateTime now) {
        return jdbc.query("SELECT id,user_id,refresh_token_hash,expires_at,revoked_at,created_at "
                        + "FROM sessions WHERE user_id=? AND revoked_at IS NULL AND expires_at > ? "
                        + "ORDER BY created_at DESC, id", this::map, userId, now);
    }
    public Optional<UserRecord> findUser(String id) { return jdbc.query("SELECT id,email,password_hash,status,must_change_password,email_verified,password_changed_at,created_at FROM users WHERE id=?", (rs,n)->new UserRecord(rs.getString("id"),rs.getString("email"),rs.getString("password_hash"),rs.getString("status"),rs.getBoolean("must_change_password"),rs.getBoolean("email_verified"),rs.getObject("password_changed_at",OffsetDateTime.class),rs.getObject("created_at",OffsetDateTime.class)), id).stream().findFirst(); }
    public boolean revoke(String id, String reason) { return jdbc.update("UPDATE sessions SET revoked_at=CURRENT_TIMESTAMP, revoked_reason=? WHERE id=? AND revoked_at IS NULL", reason,id) == 1; }
    public void revokeAllExcept(String userId, String sessionId, String reason) { jdbc.update("UPDATE sessions SET revoked_at=CURRENT_TIMESTAMP, revoked_reason=? WHERE user_id=? AND id<>? AND revoked_at IS NULL", reason, userId, sessionId); }
    public boolean isUsable(String sessionId, String userId) {
        Integer hits = jdbc.queryForObject("SELECT COUNT(*) FROM sessions s JOIN users u ON u.id = s.user_id "
                + "WHERE s.id=? AND s.user_id=? AND s.revoked_at IS NULL AND s.expires_at > CURRENT_TIMESTAMP "
                + "AND u.status='active'", Integer.class, sessionId, userId);
        return hits != null && hits > 0;
    }
    public void revokeAllForUser(String userId, String reason) { jdbc.update("UPDATE sessions SET revoked_at=CURRENT_TIMESTAMP, revoked_reason=? WHERE user_id=? AND revoked_at IS NULL", reason, userId); }
    private SessionRecord map(java.sql.ResultSet rs,int row)throws java.sql.SQLException{return new SessionRecord(rs.getString("id"),rs.getString("user_id"),rs.getString("refresh_token_hash"),rs.getObject("expires_at",OffsetDateTime.class),rs.getObject("revoked_at",OffsetDateTime.class),rs.getObject("created_at",OffsetDateTime.class));}
}
