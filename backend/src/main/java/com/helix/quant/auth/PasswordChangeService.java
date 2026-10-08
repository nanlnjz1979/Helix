package com.helix.quant.auth;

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
    private final Clock clock;

    public PasswordChangeService(PasswordChangeChallengeRepository challenges, UserRepository users,
                                 SessionRepository sessions, PasswordService passwords,
                                 AuthTokenPort tokens, MfaService mfa, Clock clock) {
        this.challenges = challenges;
        this.users = users;
        this.sessions = sessions;
        this.passwords = passwords;
        this.tokens = tokens;
        this.mfa = mfa;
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
        if (mfa != null && mfa.isEnabled(user.id())) return mfa.createChallenge(user.id());
        return issueSession(new UserRecord(user.id(), user.email(), "updated", user.status(), false, now(), user.createdAt()));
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
