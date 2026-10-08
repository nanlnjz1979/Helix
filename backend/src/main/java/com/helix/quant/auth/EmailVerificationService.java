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
 * 邮箱验证服务：签发验证令牌并投递，校验令牌完成验证。
 * 令牌 32 字节随机、只存 SHA-256 哈希、15 分钟有效且一次性；
 * 同一来源 1 分钟内重复请求会被抑制；投递失败时立即消费令牌以免留下可用凭据；
 * 请求入口对不存在/已激活/已验证的邮箱静默返回，避免账号枚举。
 */
@Service
public class EmailVerificationService {
    private static final int TOKEN_BYTES = 32;
    // 同来源请求抑制窗口（分钟），防止重复发信。
    private static final int REQUEST_WINDOW_MINUTES = 1;
    // 验证令牌有效期（分钟）。
    private static final int TOKEN_TTL_MINUTES = 15;

    private final EmailVerificationRequestRepository requests;
    private final UserRepository users;
    private final EmailVerificationDelivery delivery;
    private final JdbcOperations jdbc;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public EmailVerificationService(EmailVerificationRequestRepository requests, UserRepository users,
                                    EmailVerificationDelivery delivery, JdbcOperations jdbc, Clock clock) {
        this.requests = requests;
        this.users = users;
        this.delivery = delivery;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public void request(String rawEmail, String sourceIp) {
        String email = normalizeEmailOrNull(rawEmail);
        if (email == null) return;
        users.findByEmail(email)
                .filter(user -> "active".equals(user.status()) && !user.emailVerified())
                .ifPresent(user -> issue(user, sourceIp == null || sourceIp.isBlank() ? "unknown" : sourceIp.trim()));
    }

    @Transactional
    public void issue(UserRecord user, String sourceValue) {
        if (user.emailVerified()) return;
        OffsetDateTime now = now();
        String sourceHash = sha256(sourceValue == null || sourceValue.isBlank() ? "unknown" : sourceValue);
        if (requests.findRecentActive(user.id(), sourceHash, now,
                now.minusMinutes(REQUEST_WINDOW_MINUTES)).isPresent()) return;

        String token = newToken();
        OffsetDateTime expiresAt = now.plusMinutes(TOKEN_TTL_MINUTES);
        EmailVerificationRequestRecord request = new EmailVerificationRequestRecord(
                AuthTokenService.newId("evr_"), user.id(), sha256(token), expiresAt, null, sourceHash, now);
        requests.create(request);
        try {
            delivery.deliverVerification(user.email(), token, expiresAt);
        } catch (RuntimeException deliveryFailure) {
            requests.consume(request.id(), now);
        }
    }

    @Transactional
    public void verify(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new AuthenticationFailureException("邮箱验证令牌无效或已过期");
        }
        OffsetDateTime now = now();
        EmailVerificationRequestRecord request = requests.findByTokenHash(sha256(rawToken))
                .filter(value -> value.isUsable(now))
                .orElseThrow(() -> new AuthenticationFailureException("邮箱验证令牌无效或已过期"));
        UserRecord user = users.findById(request.userId())
                .filter(value -> "active".equals(value.status()))
                .orElseThrow(() -> new AuthenticationFailureException("账号不可用"));
        if (!requests.consume(request.id(), now)) {
            throw new AuthenticationFailureException("邮箱验证令牌无效或已消费");
        }
        users.markEmailVerified(user.id(), now);
        jdbc.update("INSERT INTO audit_logs "
                        + "(id, actor_id, action, resource_type, resource_id, reason, outcome, "
                        + "before_json, after_json, occurred_at, created_at) "
                        + "VALUES (?, NULL, 'EMAIL_VERIFIED', 'user', ?, "
                        + "'email verification completed', 'SUCCESS', '{}'::jsonb, "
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
            throw new IllegalStateException("无法生成邮箱验证摘要", exception);
        }
    }
}
