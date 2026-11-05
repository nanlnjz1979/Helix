package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * 改密服务：为需要改密的用户签发挑战，并用挑战完成改密。
 * 挑战一次性且限时（10 分钟）；改密成功后按是否启用 MFA 决定直接下发会话还是先过 MFA；
 * 口令强度要求较严格（16-128 位且不得包含常见词、项目名或邮箱信息）。
 */
@Service
public class PasswordChangeService {
    private final PasswordChangeChallengeRepository challenges;
    private final UserRepository users;
    private final SessionRepository sessions;
    private final PasswordService passwords;
    private final AuthTokenPort tokens;
    private final MfaService mfa;
    private final JdbcOperations jdbc;
    private final Clock clock;

    public PasswordChangeService(PasswordChangeChallengeRepository challenges, UserRepository users,
                                 SessionRepository sessions, PasswordService passwords,
                                 AuthTokenPort tokens, MfaService mfa, JdbcOperations jdbc, Clock clock) {
        this.challenges = challenges;
        this.users = users;
        this.sessions = sessions;
        this.passwords = passwords;
        this.tokens = tokens;
        this.mfa = mfa;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public PasswordChangeRequiredResponse createChallenge(String userId) {
        PasswordChangeChallengeRecord challenge = challenges.create(userId, now().plusMinutes(10));
        return new PasswordChangeRequiredResponse(challenge.id(), challenge.expiresAt());
    }

    @Transactional
    public AuthSessionResponse change(String challengeId, String rawPassword) {
        PasswordChangeChallengeRecord challenge = challenges.findById(challengeId)
                .filter(value -> value.isUsable(now()))
                .orElseThrow(() -> new AuthenticationFailureException("密码修改挑战无效或已过期"));
        UserRecord user = users.findById(challenge.userId())
                .filter(candidate -> "active".equals(candidate.status()))
                .orElseThrow(() -> new AuthenticationFailureException("账号不可用"));
        validatePassword(rawPassword, user.email());
        if (!challenges.consume(challenge.id())) {
            throw new AuthenticationFailureException("密码修改挑战无效或已消费");
        }
        users.updateCredentials(user.id(), user.email(), passwords.hash(rawPassword), false, now());
        // 强制改密（通常是管理员重置口令）后，旧会话必须立刻作废：
        // 否则重置之前流出去的 refresh token 还能继续换新令牌，等于没重置。
        sessions.revokeAllForUser(user.id(), "password_changed");
        recordPasswordChanged(user, "forced password change after administrator reset");
        if (mfa != null && mfa.isEnabled(user.id())) return mfa.createChallenge(user.id());
        AuthSessionResponse response = issueSession(new UserRecord(user.id(), user.email(), "updated", user.status(), false, now(), user.createdAt()));
        // 强制改密完成后直接签发会话，等同一次登录完成，累加登录次数（走 MFA 分支时由 MfaService 累加）。
        users.incrementLoginCount(user.id());
        return response;
    }

    /**
     * 用户自助改密：校验当前口令后设置新口令，不签发新会话。
     *
     * <p>与 {@link #change(String, String)} 的区别：那条是「管理员重置后必须改密」的挑战流程，
     * 用 16 位以上的强口令要求；这里是用户主动改密，强度与注册保持一致（8–128 位），
     * 并且必须验证当前口令——验证失败的消息需要回显，所以抛
     * {@link PasswordChangeValidationException} 而不是认证失败异常（后者对外会被抹成「认证失败」）。</p>
     */
    @Transactional
    public void changeWithCurrentPassword(String userId, String currentSessionId,
                                          String currentPassword, String newPassword) {
        UserRecord user = users.findById(userId)
                .filter(candidate -> "active".equals(candidate.status()))
                .orElseThrow(() -> new AuthenticationFailureException("账号不可用"));
        if (currentPassword == null || !passwords.matches(currentPassword, user.passwordHash())) {
            throw new PasswordChangeValidationException("当前密码不正确");
        }
        validateSelfServicePassword(newPassword, currentPassword);
        users.updateCredentials(user.id(), user.email(), passwords.hash(newPassword), false, now());
        recordPasswordChanged(user, "self-service password change");
        // 改密后让其他设备下线，当前设备保留——否则被盗的 refresh token 在受害者改密后
        // 仍能换出新令牌，改密就白改了。
        if (currentSessionId == null || currentSessionId.isBlank()) {
            sessions.revokeAllForUser(user.id(), "password_changed");
        } else {
            sessions.revokeAllExcept(user.id(), currentSessionId, "password_changed");
        }
    }

    /**
     * 记录一次口令变更到审计日志。
     *
     * <p>此前三条改密路径都不写审计，只有管理员发起的重置（PasswordResetService）
     * 才留痕。结果是「用户自己改了密码」这件事在审计日志里完全不可见——
     * 排查口令问题时无法回答「谁在什么时候改的」。这里补齐记录：
     * 动作名区分自助改密与管理员强制改密，便于事后区分责任来源。
     *
     * <p>不记录新旧口令明文或哈希，只记邮箱，便于定位账号。
     */
    private void recordPasswordChanged(UserRecord user, String reason) {
        jdbc.update("INSERT INTO audit_logs "
                        + "(id, actor_id, action, resource_type, resource_id, reason, outcome, "
                        + "before_json, after_json, occurred_at, created_at) "
                        + "VALUES (?, ?, 'PASSWORD_CHANGED', 'user', ?, ?, 'SUCCESS', '{}'::jsonb, "
                        + "jsonb_build_object('email', ?), CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                AuthTokenService.newId("aud_"), user.id(), user.id(), reason, user.email());
    }

    /** 自助改密的口令强度：与注册一致，另禁止新旧相同。 */
    private static void validateSelfServicePassword(String value, String currentPassword) {
        if (value == null || value.length() < 8 || value.length() > 128) {
            throw new PasswordChangeValidationException("新密码长度必须为 8-128 位");
        }
        if (value.equals(currentPassword)) {
            throw new PasswordChangeValidationException("新密码不能与当前密码相同");
        }
    }

    private AuthSessionResponse issueSession(UserRecord user) {
        OffsetDateTime createdAt = now();
        String sessionId = AuthTokenService.newId("ses_");
        SessionRecord placeholder = new SessionRecord(sessionId, user.id(), null,
                createdAt.plusDays(30), null, createdAt);
        String refresh = tokens.issueRefreshToken(placeholder);
        SessionRecord session = new SessionRecord(sessionId, user.id(), tokens.hashRefreshToken(refresh),
                placeholder.expiresAt(), null, createdAt);
        sessions.insert(session);
        return new AuthSessionResponse(tokens.issueAccessToken(user, session), refresh, "Bearer",
                tokens.accessTtlSeconds(), user.id());
    }

    private OffsetDateTime now() { return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC); }

    private static void validatePassword(String value, String email) {
        if (value == null || value.length() < 16 || value.length() > 128) {
            throw new AuthenticationFailureException("管理员密码长度必须为 16-128 位");
        }
        String candidate = value.toLowerCase(java.util.Locale.ROOT);
        if (candidate.contains("password") || candidate.contains("admin") || candidate.contains("helix")
                || candidate.equals("1234567890123456") || candidate.equals("qwertyuiopasdfgh")) {
            throw new AuthenticationFailureException("管理员密码不能包含常见密码或项目/账号信息");
        }
        if (email != null) {
            String localPart = email.substring(0, email.indexOf('@')).toLowerCase(java.util.Locale.ROOT);
            if (localPart.length() >= 4 && candidate.contains(localPart)) {
                throw new AuthenticationFailureException("管理员密码不能包含邮箱信息");
            }
        }
    }
}
