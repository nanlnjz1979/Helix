package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * UserRepository 的 JDBC 实现（表 users）。
 * 邮箱查询按大小写不敏感匹配（LOWER(email)=LOWER(?)），避免同一邮箱以不同大小写重复注册。
 */
@Repository
public class JdbcUserRepository implements UserRepository {
    private final JdbcOperations jdbc;
    public JdbcUserRepository(JdbcOperations jdbc) { this.jdbc = jdbc; }
    private static final String SELECT = "SELECT id,email,password_hash,status,must_change_password,email_verified,password_changed_at,created_at,username,full_name,phone FROM users ";
    public Optional<UserRecord> findByEmail(String email) { return jdbc.query(SELECT + "WHERE LOWER(email)=LOWER(?)", this::map, email).stream().findFirst(); }
    public Optional<UserRecord> findById(String id) { return jdbc.query(SELECT + "WHERE id=?", this::map, id).stream().findFirst(); }
    public Optional<UserRecord> findByUsername(String username) {
        if (username == null || username.isBlank()) return Optional.empty();
        return jdbc.query(SELECT + "WHERE LOWER(username)=LOWER(?)", this::map, username).stream().findFirst();
    }
    public UserRecord insert(UserRecord user) { jdbc.update("INSERT INTO users(id,email,password_hash,status,must_change_password,email_verified,password_changed_at,created_at,username,full_name,phone) VALUES(?,?,?,?,?,?,?,?,?,?,?)", user.id(), user.email(), user.passwordHash(), user.status(), user.mustChangePassword(), user.emailVerified(), user.passwordChangedAt(), user.createdAt(), user.username(), user.fullName(), user.phone()); return user; }
    public void markEmailVerified(String userId, OffsetDateTime verifiedAt) { jdbc.update("UPDATE users SET email_verified=true, email_verified_at=? WHERE id=?", verifiedAt, userId); }
    public void updateCredentials(String userId, String email, String passwordHash,
                                  boolean mustChangePassword, OffsetDateTime passwordChangedAt) {
        jdbc.update("UPDATE users SET email=?, password_hash=?, must_change_password=?, password_changed_at=? WHERE id=?",
                email, passwordHash, mustChangePassword, passwordChangedAt, userId);
    }
    public boolean updateProfile(String userId, String username, String fullName, String phone) {
        return jdbc.update("UPDATE users SET username=?, full_name=?, phone=? WHERE id=?",
                username, fullName, phone, userId) == 1;
    }
    public void incrementLoginCount(String userId) {
        jdbc.update("UPDATE users SET login_count = login_count + 1 WHERE id=?", userId);
    }
    private UserRecord map(java.sql.ResultSet rs, int row) throws java.sql.SQLException { return new UserRecord(rs.getString("id"), rs.getString("email"), rs.getString("password_hash"), rs.getString("status"), rs.getBoolean("must_change_password"), rs.getBoolean("email_verified"), rs.getObject("password_changed_at", OffsetDateTime.class), rs.getObject("created_at", OffsetDateTime.class), rs.getString("username"), rs.getString("full_name"), rs.getString("phone")); }
}
