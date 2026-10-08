package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;

/**
 * 密码重置服务：自助重置与管理端代重置。
 * 令牌 32 字节随机、只存哈希、15 分钟有效且一次性；同来源 1 分钟内重复请求被抑制；
 * 重置成功后撤销该用户全部会话；投递失败时立即消费令牌以免留下可用凭据；
 * 自助请求对不存在/非激活账号静默返回，避免账号枚举。
 */
@Service
public class PasswordResetService {
    private static final int TOKEN_BYTES = 32;
    // 同来源请求抑制窗口（分钟），防止重复发信。
    private static final int REQUEST_WINDOW_MINUTES = 1;
    // 重置令牌有效期（分钟）。
    private static final int TOKEN_TTL_MINUTES = 15;

    private final PasswordResetRequestRepository requests;
    private final UserRepository users;
    private final SessionRepository sessions;
    private final PasswordService passwords;
    private final PasswordResetDelivery delivery;
    private final JdbcOperations jdbc;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public PasswordResetService(PasswordResetRequestRepository requests, UserRepository users,
                                SessionRepository sessions, PasswordService passwords,
                                PasswordResetDelivery delivery, JdbcOperations jdbc, Clock clock) {
        this.requests = requests;
        this.users = users;
        this.sessions = sessions;
        this.passwords = passwords;
        this.delivery = delivery;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public void requestReset(String rawEmail, String sourceIp) {
        String email = normalizeEmailOrNull(rawEmail);
        if (email == null) return;

        Optional<UserRecord> candidate = users.findByEmail(email)
                .filter(user -> "active".equals(user.status()));
        if (candidate.isEmpty()) return;

        issueReset(candidate.get(), sourceIp == null || sourceIp.isBlank() ? "unknown" : sourceIp.trim());
    }

    @Transactional
    public void requestAdminReset(String actorId, String userId) {
        UserRecord user = users.findById(userId)
                .orElseThrow(() -> new AuthenticationFailureException("账号不存在"));
        issueReset(user, "admin:" + (actorId == null ? "unknown" : actorId));
    }

    private void issueReset(UserRecord user, String sourceValue) {

        OffsetDateTime now = now();
        String sourceHash = sha256(sourceValue);
        if (requests.findRecentActive(user.id(), sourceHash, now,
                now.minusMinutes(REQUEST_WINDOW_MINUTES)).isPresent()) return;

        String token = newToken();
        OffsetDateTime expiresAt = now.plusMinutes(TOKEN_TTL_MINUTES);
        PasswordResetRequestRecord request = new PasswordResetRequestRecord(
                AuthTokenService.newId("prr_"), user.id(), sha256(token), expiresAt, null,
                sourceHash, now);
        requests.create(request);
        try {
            delivery.deliver(user.email(), token, expiresAt);
        } catch (RuntimeException deliveryFailure) {
            // The public response remains generic, but a failed provider must not leave a usable token.
            requests.consume(request.id(), now);
        }
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new AuthenticationFailureException("密码重置令牌无效或已过期");
        }
        PasswordResetRequestRecord request = requests.findByTokenHash(sha256(rawToken))
                .filter(value -> value.isUsable(now()))
                .orElseThrow(() -> new AuthenticationFailureException("密码重置令牌无效或已过期"));
        UserRecord user = users.findById(request.userId())
                .filter(candidate -> "active".equals(candidate.status()))
                .orElseThrow(() -> new AuthenticationFailureException("账号不可用"));
        validatePassword(newPassword);

        OffsetDateTime changedAt = now();
        if (!requests.consume(request.id(), changedAt)) {
            throw new AuthenticationFailureException("密码重置令牌无效或已消费");
        }
        users.updateCredentials(user.id(), user.email(), passwords.hash(newPassword), false, changedAt);
        if (!user.emailVerified()) {
            users.markEmailVerified(user.id(), changedAt);
        }
        sessions.revokeAllForUser(user.id(), "password_reset");
        jdbc.update("INSERT INTO audit_logs "
                        + "(id, actor_id, action, resource_type, resource_id, reason, outcome, "
                        + "before_json, after_json, occurred_at, created_at) "
                        + "VALUES (?, NULL, 'PASSWORD_RESET', 'user', ?, "
                        + "'self-service password reset', 'SUCCESS', '{}'::jsonb, "
                        + "jsonb_build_object('email', ?), CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                AuthTokenService.newId("aud_"), user.id(), user.email());
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void validatePassword(String value) {
        if (value == null || value.length() < 8 || value.length() > 128) {
            throw new PasswordResetValidationException("密码长度必须为 8-128 位");
        }
    }

    private static String normalizeEmailOrNull(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.contains("@") ? normalized : null;
    }

    static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) result.append(String.format("%02x", item));
            return result.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("无法生成密码重置摘要", exception);
        }
    }
}
