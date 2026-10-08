package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

/**
 * 一次性管理员初始化与恢复服务。
 * bootstrap：在 guard 未置位且不存在受保护管理员时创建首个 ADMIN 用户，并在同一事务内置位 guard（FOR UPDATE 防并发重复初始化）。
 * reset：以 reset nonce 幂等恢复受保护管理员口令（nonce 与上次相同则视为已执行，返回 "already-reset"），
 * 恢复后撤销其全部会话、作废旧改密挑战并要求下次登录改密。
 * 口令强度要求 16-128 位且不得包含常见词、项目名或邮箱信息。
 */
@Service
public class AdminBootstrapService {
    private static final String GUARD_SQL =
            "SELECT bootstrapped_at FROM admin_bootstrap_guard WHERE id = 1 FOR UPDATE";
    private static final String ADMIN_CATEGORY_SQL = """
            SELECT id
            FROM member_categories
            WHERE code = 'ADMIN'
              AND status = 'active'
              AND policy_version_id IS NOT NULL
            """;
    private static final String ADMIN_COUNT_SQL = """
            SELECT COUNT(*)
            FROM user_member_categories umc
            JOIN member_categories mc ON mc.id = umc.category_id
            WHERE mc.code = 'ADMIN'
              AND mc.status = 'active'
              AND umc.effective_at <= CURRENT_TIMESTAMP
              AND (umc.expires_at IS NULL OR umc.expires_at > CURRENT_TIMESTAMP)
            """;
    private static final String PROTECTED_ADMIN_USERS_SQL = """
            SELECT u.id, u.email, u.password_hash, u.status,
                   u.must_change_password, u.password_changed_at, u.created_at
            FROM users u
            JOIN user_member_categories umc ON umc.user_id = u.id
            JOIN member_categories mc ON mc.id = umc.category_id
            WHERE mc.code = 'ADMIN'
              AND mc.status = 'active'
              AND umc.effective_at <= CURRENT_TIMESTAMP
              AND (umc.expires_at IS NULL OR umc.expires_at > CURRENT_TIMESTAMP)
            FOR UPDATE OF u
            """;

    private final JdbcOperations jdbc;
    private final UserRepository users;
    private final PasswordService passwords;
    private final Clock clock;
    private final SessionRepository sessions;
    private final PasswordChangeChallengeRepository passwordChangeChallenges;

    public AdminBootstrapService(JdbcOperations jdbc, UserRepository users,
                                 PasswordService passwords, Clock clock) {
        this(jdbc, users, passwords, clock, null, null);
    }

    @Autowired
    public AdminBootstrapService(JdbcOperations jdbc, UserRepository users,
                                 PasswordService passwords, Clock clock,
                                 SessionRepository sessions,
                                 PasswordChangeChallengeRepository passwordChangeChallenges) {
        this.jdbc = jdbc;
        this.users = users;
        this.passwords = passwords;
        this.clock = clock;
        this.sessions = sessions;
        this.passwordChangeChallenges = passwordChangeChallenges;
    }

    @Transactional
    public String bootstrap(String rawEmail, String rawPassword) {
        String email = normalizeEmail(rawEmail);
        validatePassword(email, rawPassword);

        Integer guardCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM admin_bootstrap_guard WHERE id = 1", Integer.class);
        if (guardCount == null || guardCount != 1) {
            throw new IllegalStateException("管理员 bootstrap guard 未初始化");
        }
        OffsetDateTime bootstrappedAt = jdbc.queryForObject(GUARD_SQL, OffsetDateTime.class);
        if (bootstrappedAt != null) {
            throw new IllegalStateException("管理员 bootstrap 已完成");
        }

        Long adminCount = jdbc.queryForObject(ADMIN_COUNT_SQL, Long.class);
        if (adminCount != null && adminCount > 0) {
            throw new IllegalStateException("受保护管理员已存在");
        }
        if (users.findByEmail(email).isPresent()) {
            throw new IllegalStateException("管理员邮箱已存在");
        }
        String categoryId = jdbc.queryForObject(ADMIN_CATEGORY_SQL, String.class);
        if (categoryId == null || categoryId.isBlank()) {
            throw new IllegalStateException("ADMIN 人员类别尚未初始化或不可用");
        }

        UserRecord user = new UserRecord(
                AuthTokenService.newId("usr_"),
                email,
                passwords.hash(rawPassword),
                "active",
                true,
                null,
                OffsetDateTime.now(clock));
        users.insert(user);

        jdbc.update("""
                INSERT INTO user_member_categories
                    (user_id, category_id, assigned_at, assigned_by, effective_at)
                VALUES (?, ?, CURRENT_TIMESTAMP, 'bootstrap', CURRENT_TIMESTAMP)
                """, user.id(), categoryId);

        jdbc.update("""
                INSERT INTO audit_logs
                    (id, actor_id, action, resource_type, resource_id, reason, outcome,
                     before_json, after_json, occurred_at, created_at)
                VALUES (?, NULL, 'ADMIN_BOOTSTRAP', 'user', ?,
                        'one-time administrator bootstrap', 'SUCCESS',
                        '{}'::jsonb, jsonb_build_object('email', ?),
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, AuthTokenService.newId("aud_"), user.id(), user.email());
        jdbc.update("UPDATE admin_bootstrap_guard SET bootstrapped_at = CURRENT_TIMESTAMP WHERE id = 1");
        return user.id();
    }

    @Transactional
    public String reset(String rawEmail, String rawPassword, String resetNonce) {
        String email = normalizeEmail(rawEmail);
        validatePassword(email, rawPassword);
        if (resetNonce == null || resetNonce.isBlank()) {
            throw new IllegalStateException("管理员 bootstrap 恢复必须配置 reset nonce");
        }
        ensureGuardExists();
        OffsetDateTime bootstrappedAt = jdbc.queryForObject(GUARD_SQL, OffsetDateTime.class);
        if (bootstrappedAt == null) {
            throw new IllegalStateException("管理员 bootstrap 尚未完成，不能执行恢复");
        }
        String previousNonce = jdbc.queryForObject(
                "SELECT last_reset_nonce FROM admin_bootstrap_guard WHERE id = 1 FOR UPDATE",
                String.class);
        if (resetNonce.equals(previousNonce)) return "already-reset";

        List<UserRecord> protectedAdmins = jdbc.query(PROTECTED_ADMIN_USERS_SQL,
                (rs, row) -> new UserRecord(
                        rs.getString("id"), rs.getString("email"), rs.getString("password_hash"),
                        rs.getString("status"), rs.getBoolean("must_change_password"),
                        rs.getObject("password_changed_at", OffsetDateTime.class),
                        rs.getObject("created_at", OffsetDateTime.class)));
        UserRecord configuredUser = users.findByEmail(email).orElse(null);
        UserRecord target;
        if (configuredUser != null) {
            target = protectedAdmins.stream()
                    .filter(user -> user.id().equals(configuredUser.id()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("配置的管理员邮箱属于非受保护管理员"));
        } else if (protectedAdmins.size() == 1) {
            target = protectedAdmins.get(0);
        } else {
            throw new IllegalStateException("无法唯一确定需要恢复的受保护管理员");
        }
        if (sessions == null) throw new IllegalStateException("管理员恢复会话服务未配置");
        if (passwordChangeChallenges == null) throw new IllegalStateException("管理员恢复密码挑战服务未配置");

        String passwordHash = passwords.hash(rawPassword);
        passwordChangeChallenges.revokeAllForUser(target.id());
        users.updateCredentials(target.id(), email, passwordHash, true, null);
        sessions.revokeAllForUser(target.id(), "admin_bootstrap_reset");
        jdbc.update("""
                INSERT INTO audit_logs
                    (id, actor_id, action, resource_type, resource_id, reason, outcome,
                     before_json, after_json, occurred_at, created_at)
                VALUES (?, NULL, 'ADMIN_BOOTSTRAP_RESET', 'user', ?,
                        'one-time administrator bootstrap recovery', 'SUCCESS',
                        '{}'::jsonb, jsonb_build_object('email', ?),
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, AuthTokenService.newId("aud_"), target.id(), email);
        jdbc.update("UPDATE admin_bootstrap_guard SET last_reset_nonce = ? WHERE id = 1", resetNonce);
        return target.id();
    }

    @Transactional(readOnly = true)
    public boolean isBootstrapped() {
        OffsetDateTime bootstrappedAt = jdbc.queryForObject(
                "SELECT bootstrapped_at FROM admin_bootstrap_guard WHERE id = 1",
                OffsetDateTime.class);
        return bootstrappedAt != null;
    }

    private void ensureGuardExists() {
        Integer guardCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM admin_bootstrap_guard WHERE id = 1", Integer.class);
        if (guardCount == null || guardCount != 1) {
            throw new IllegalStateException("管理员 bootstrap guard 未初始化");
        }
    }

    private static String normalizeEmail(String value) {
        if (value == null || value.isBlank() || !value.contains("@")) {
            throw new IllegalStateException("管理员邮箱格式不正确");
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static void validatePassword(String email, String value) {
        if (value == null || value.length() < 16 || value.length() > 128) {
            throw new IllegalStateException("管理员密码长度必须为 16-128 位");
        }
        String candidate = value.toLowerCase(Locale.ROOT);
        if (candidate.contains("password") || candidate.contains("admin") || candidate.contains("helix")
                || candidate.equals("1234567890123456") || candidate.equals("qwertyuiopasdfgh")) {
            throw new IllegalStateException("管理员密码不能包含常见密码或项目/账号信息");
        }
        String localPart = email.substring(0, email.indexOf('@')).toLowerCase(Locale.ROOT);
        if (localPart.length() >= 4 && candidate.contains(localPart)) {
            throw new IllegalStateException("管理员密码不能包含邮箱信息");
        }
    }
}
