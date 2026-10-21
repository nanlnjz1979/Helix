package com.helix.quant.auth;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import com.helix.quant.system.Ids;

/**
 * AuthTokenPort 的自包含实现：基于 HMAC-SHA256 的自定义令牌（非 JWT）。
 * 访问令牌载荷为 userId.sessionId.签发时间.过期时间，签名以常数时间比较校验；
 * 刷新令牌载荷为 sessionId.随机数，服务端只保存其 SHA-256 哈希。
 * 签名密钥长度须 ≥32 字符，否则构造失败。
 */
public class AuthTokenService implements AuthTokenPort {
    private final byte[] signingKey;
    private final Clock clock;
    private final long accessTtlSeconds;
    private final SecureRandom random = new SecureRandom();

    public AuthTokenService(String signingSecret, Clock clock, long accessTtlSeconds) {
        if (signingSecret == null || signingSecret.length() < 32) {
            throw new IllegalArgumentException(
                    "认证签名密钥未配置或过短：请通过 HELIX_AUTH_SIGNING_SECRET 注入至少 32 个字符的随机值");
        }
        this.signingKey = signingSecret.getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
        this.accessTtlSeconds = accessTtlSeconds;
    }

    @Override
    public String issueAccessToken(UserRecord user, SessionRecord session) {
        long now = clock.instant().getEpochSecond();
        String payload = user.id() + "." + session.id() + "." + now + "." + (now + accessTtlSeconds);
        return encode(payload) + "." + sign(payload);
    }

    @Override
    public AuthPrincipal parseAccessToken(String token) {
        try {
            String[] parts = token.split("\\.", -1);
            if (parts.length != 2) throw new IllegalArgumentException();
            String payload = decode(parts[0]);
            if (!MessageDigest.isEqual(sign(payload).getBytes(StandardCharsets.US_ASCII),
                    parts[1].getBytes(StandardCharsets.US_ASCII))) throw new IllegalArgumentException();
            String[] fields = payload.split("\\.", -1);
            long expiresAt = Long.parseLong(fields[3]);
            if (fields.length != 4 || clock.instant().getEpochSecond() >= expiresAt) throw new IllegalArgumentException();
            return new AuthPrincipal(fields[0], fields[1]);
        } catch (RuntimeException exception) {
            throw new AuthenticationFailureException("访问令牌无效或已过期");
        }
    }

    @Override
    public String issueRefreshToken(SessionRecord ignored) {
        String payload = ignored.id() + "." + UUID.randomUUID();
        return encode(payload) + "." + sign(payload);
    }

    @Override
    public String verifyRefreshToken(String token) {
        try {
            String[] parts = token.split("\\.", -1);
            if (parts.length != 2) throw new IllegalArgumentException();
            String payload = decode(parts[0]);
            if (!MessageDigest.isEqual(sign(payload).getBytes(StandardCharsets.US_ASCII),
                    parts[1].getBytes(StandardCharsets.US_ASCII))) throw new IllegalArgumentException();
            String[] fields = payload.split("\\.", -1);
            if (fields.length != 2 || fields[0].isBlank()) throw new IllegalArgumentException();
            return fields[0];
        } catch (RuntimeException exception) {
            throw new AuthenticationFailureException("刷新令牌无效");
        }
    }

    @Override
    public String hashRefreshToken(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Override
    public long accessTtlSeconds() { return accessTtlSeconds; }

    private String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private String decode(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }

    private String sign(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static String newId(String prefix) {
        return Ids.generate(prefix);
    }
}
