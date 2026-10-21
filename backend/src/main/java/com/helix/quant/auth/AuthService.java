package com.helix.quant.auth;

import com.helix.quant.entitlement.DefaultEntitlementProvisioner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * 认证核心服务：注册、登录、刷新令牌。
 * 登录按「口令 → 邮箱已验证 → 强制改密 → MFA」的顺序校验，任一中间态返回对应挑战响应而非会话；
 * 刷新令牌为轮换式：校验旧会话有效且哈希匹配后撤销旧会话并签发新会话；
 * 口令错误与账号不存在返回同一文案以防账号枚举。
 * 多个构造器用于兼容不同装配场景（如无 MFA、无邮箱验证的精简部署）。
 */
@Service
public class AuthService {
    private final UserRepository users;
    private final SessionRepository sessions;
    private final AuthTokenPort tokens;
    private final PasswordService passwords;
    private final MfaService mfa;
    private final DefaultEntitlementProvisioner defaultEntitlements;
    private final PasswordChangeService passwordChanges;
    private final EmailVerificationService emailVerification;
    private final Clock clock;
    /**
     * 账号不存在时用来「陪跑」一次哈希比较的占位值。
     * 不这么做的话，未注册邮箱会在 BCrypt 之前就短路返回，响应时间明显短于已注册邮箱，
     * 等于把「这个邮箱有没有注册」告诉任何人。
     */
    private final String absentAccountHash;

    public AuthService(UserRepository users, SessionRepository sessions, AuthTokenPort tokens,
                       PasswordService passwords, Clock clock) {
        this(users, sessions, tokens, passwords, null, null, null, null, clock);
    }

    @Autowired
    public AuthService(UserRepository users, SessionRepository sessions, AuthTokenPort tokens,
                       PasswordService passwords, MfaService mfa,
                       DefaultEntitlementProvisioner defaultEntitlements,
                       PasswordChangeService passwordChanges,
                       EmailVerificationService emailVerification, Clock clock) {
        this.users = users;
        this.sessions = sessions;
        this.tokens = tokens;
        this.passwords = passwords;
        this.mfa = mfa;
        this.defaultEntitlements = defaultEntitlements;
        this.passwordChanges = passwordChanges;
        this.emailVerification = emailVerification;
        this.clock = clock;
        this.absentAccountHash = passwords.hash("helix-absent-account-placeholder");
    }

    public AuthService(UserRepository users, SessionRepository sessions, AuthTokenPort tokens,
                       PasswordService passwords, MfaService mfa,
                       DefaultEntitlementProvisioner defaultEntitlements,
                       PasswordChangeService passwordChanges, Clock clock) {
        this(users, sessions, tokens, passwords, mfa, defaultEntitlements, passwordChanges, null, clock);
    }

    public AuthService(UserRepository users, SessionRepository sessions, AuthTokenPort tokens,
                       PasswordService passwords, MfaService mfa,
                       DefaultEntitlementProvisioner defaultEntitlements, Clock clock) {
        this(users, sessions, tokens, passwords, mfa, defaultEntitlements, null, clock);
    }

    public AuthService(UserRepository users, SessionRepository sessions, AuthTokenPort tokens,
                       PasswordService passwords, MfaService mfa, Clock clock) {
        this(users, sessions, tokens, passwords, mfa, null, clock);
    }

    @Transactional
    public AuthSessionResponse register(String email, String rawPassword) {
        String normalized = normalizeEmail(email);
        validatePassword(rawPassword);
        if (users.findByEmail(normalized).isPresent()) throw new EmailAlreadyExistsException(normalized);
        UserRecord user;
        try {
            user = users.insert(new UserRecord(AuthTokenService.newId("usr_"), normalized,
                    passwords.hash(rawPassword), "active", false, false, null, now()));
        } catch (DuplicateKeyException exception) {
            throw new EmailAlreadyExistsException(normalized);
        }
        if (emailVerification != null) {
            emailVerification.issue(user, "register");
            return new EmailVerificationRequiredResponse(user.email(), user.id());
        }
        return issueSession(user);
    }

    @Transactional
    public AuthSessionResponse login(String email, String rawPassword) {
        UserRecord user = users.findByEmail(normalizeEmail(email))
                .filter(candidate -> "active".equals(candidate.status()))
                .orElse(null);
        if (user == null) {
            // 陪跑一次同等代价的哈希比较再报错，避免用响应时间判断邮箱是否已注册。
            passwords.matches(rawPassword, absentAccountHash);
            throw new AuthenticationFailureException("账号或密码错误");
        }
        if (!passwords.matches(rawPassword, user.passwordHash())) {
            throw new AuthenticationFailureException("账号或密码错误");
        }
        if (!user.emailVerified()) throw new EmailNotVerifiedException();
        if (user.mustChangePassword()) {
            if (passwordChanges == null) throw new IllegalStateException("密码修改服务未配置");
            return passwordChanges.createChallenge(user.id());
        }
        if (mfa != null && mfa.isEnabled(user.id())) return mfa.createChallenge(user.id());
        return issueLoginSession(user);
    }

    /** 登录成功：签发会话并累加登录次数（注册与令牌刷新不走这里，故不计入）。 */
    private AuthSessionResponse issueLoginSession(UserRecord user) {
        AuthSessionResponse response = issueSession(user);
        users.incrementLoginCount(user.id());
        return response;
    }

    @Transactional
    public AuthSessionResponse refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) throw new AuthenticationFailureException("刷新令牌无效");
        String sessionId = tokens.verifyRefreshToken(refreshToken);
        SessionRecord old = sessions.findById(sessionId)
                .filter(session -> session.revokedAt() == null && session.expiresAt().isAfter(now()))
                .orElseThrow(() -> new AuthenticationFailureException("刷新令牌无效或已撤销"));
        if (!tokens.hashRefreshToken(refreshToken).equals(old.refreshTokenHash())) {
            throw new AuthenticationFailureException("刷新令牌无效");
        }
        UserRecord user = sessions.findUser(old.userId())
                .filter(candidate -> "active".equals(candidate.status()))
                .orElseThrow(() -> new AuthenticationFailureException("账号不可用"));
        // 抢占式撤销：并发提交同一个 refresh token 时只有一个能撤销成功，
        // 另一个必须被拒绝，否则一个令牌能换出两个会话。
        if (!sessions.revoke(old.id(), "rotated")) {
            throw new AuthenticationFailureException("刷新令牌无效或已撤销");
        }
        return issueSession(user);
    }

    private AuthSessionResponse issueSession(UserRecord user) {
        if (defaultEntitlements != null) {
            defaultEntitlements.provision(user.id());
        }
        String sessionId = AuthTokenService.newId("ses_");
        SessionRecord placeholder = new SessionRecord(sessionId, user.id(), null,
                now().plusDays(30), null, now());
        String refresh = tokens.issueRefreshToken(placeholder);
        SessionRecord session = new SessionRecord(sessionId, user.id(), tokens.hashRefreshToken(refresh),
                placeholder.expiresAt(), null, placeholder.createdAt());
        sessions.insert(session);
        return new AuthSessionResponse(tokens.issueAccessToken(user, session), refresh, "Bearer",
                tokens.accessTtlSeconds(), user.id());
    }

    private OffsetDateTime now() { return OffsetDateTime.now(clock); }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank() || !email.contains("@")) throw new AuthenticationFailureException("邮箱格式不正确");
        return email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static void validatePassword(String password) {
        if (password == null || password.length() < 8 || password.length() > 128) {
            throw new AuthenticationFailureException("密码长度必须为 8-128 位");
        }
    }
}
