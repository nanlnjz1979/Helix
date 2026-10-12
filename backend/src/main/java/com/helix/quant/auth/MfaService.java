package com.helix.quant.auth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * MFA 服务：启用/停用、状态查询与登录二次验证。
 * 启用分两步：setup 生成加密存储的 pending 密钥（10 分钟有效），confirm 用动态码确认后置为 enabled 并一次性下发恢复码；
 * 停用需提供有效动态码或恢复码；登录二次验证挑战 5 分钟有效、最多尝试 5 次，超限作废。
 * 恢复码与动态码的校验均以密码学方式比较，恢复码消费后不可复用。
 */
@Service
public class MfaService {
    // 启用时下发的恢复码数量（一次性，用后即废）。
    private static final int RECOVERY_CODE_COUNT = 10;
    // 二次验证挑战的最大尝试次数，达到后挑战作废（防暴力枚举）。
    private static final int CHALLENGE_MAX_ATTEMPTS = 5;
    private final MfaRepository repository;
    private final UserRepository users;
    private final TotpProvider totp;
    private final MfaSecretCipher cipher;
    private final PasswordService passwords;
    private final SessionRepository sessions;
    private final AuthTokenPort tokens;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public MfaService(MfaRepository repository, UserRepository users, TotpProvider totp,
                      MfaSecretCipher cipher, PasswordService passwords, SessionRepository sessions,
                      Clock clock) {
        this(repository, users, totp, cipher, passwords, sessions, null, clock);
    }

    @Autowired
    public MfaService(MfaRepository repository, UserRepository users, TotpProvider totp,
                      MfaSecretCipher cipher, PasswordService passwords, SessionRepository sessions,
                      AuthTokenPort tokens, Clock clock) {
        this.repository = repository;
        this.users = users;
        this.totp = totp;
        this.cipher = cipher;
        this.passwords = passwords;
        this.sessions = sessions;
        this.tokens = tokens;
        this.clock = clock;
    }

    @Transactional
    public MfaResponses.MfaSetupResponse setup(String userId) {
        repository.findByUserId(userId).filter(MfaRecord::isEnabled)
                .ifPresent(ignored -> { throw new MfaAlreadyEnabledException(); });
        UserRecord user = users.findById(userId).orElseThrow(() -> new AuthenticationFailureException("认证失败"));
        String secret = totp.generateSecret();
        String ciphertext = cipher.encrypt(secret);
        OffsetDateTime expiresAt = now().plusMinutes(10);
        MfaRecord saved = repository.replacePendingSetup(userId, ciphertext, expiresAt);
        return new MfaResponses.MfaSetupResponse(saved.status(),
                totp.buildUri("Helix", user.email(), secret), saved.setupExpiresAt());
    }

    @Transactional
    public MfaResponses.MfaEnabledResponse confirm(String userId, String code) {
        MfaRecord record = pendingRecord(userId);
        if (!validCode(code) || record.setupExpiresAt() == null || !record.setupExpiresAt().isAfter(now())
                || !totp.matches(cipher.decrypt(record.secretCiphertext()), code, clock.instant())) {
            throw new MfaCodeInvalidException();
        }
        OffsetDateTime enabledAt = now();
        List<String> recoveryCodes = generateRecoveryCodes();
        List<String> hashes = recoveryCodes.stream().map(passwords::hash).toList();
        repository.enable(userId, enabledAt, hashes);
        return new MfaResponses.MfaEnabledResponse("enabled", enabledAt, recoveryCodes);
    }

    @Transactional
    public void disable(String userId, String code) {
        MfaRecord record = repository.findByUserId(userId).filter(MfaRecord::isEnabled)
                .orElseThrow(MfaNotFoundException::new);
        if (!verifyFactor(record, code, userId)) throw new MfaCodeInvalidException();
        repository.disable(userId);
        sessions.revokeAllForUser(userId, "mfa_disabled");
    }

    public boolean isEnabled(String userId) {
        return repository.findByUserId(userId).map(MfaRecord::isEnabled).orElse(false);
    }

    public MfaStatus status(String userId) {
        if (userId == null || userId.isBlank()) throw new AuthenticationFailureException("请先登录后继续");
        return repository.findByUserId(userId)
                .filter(MfaRecord::isEnabled)
                .map(record -> new MfaStatus(true, record.enabledAt()))
                .orElseGet(() -> new MfaStatus(false, null));
    }

    @Transactional
    public MfaChallengeResponse createChallenge(String userId) {
        MfaChallengeRecord challenge = repository.createChallenge(userId, now().plusMinutes(5));
        return new MfaChallengeResponse(challenge.id(), challenge.expiresAt());
    }

    @Transactional
    public AuthSessionResponse verifyChallenge(String challengeId, String code) {
        MfaChallengeRecord challenge = repository.findChallenge(challengeId)
                .filter(value -> value.isUsable(now())).orElseThrow(MfaAuthenticationException::new);
        MfaRecord record = repository.findByUserId(challenge.userId())
                .filter(MfaRecord::isEnabled).orElseThrow(MfaAuthenticationException::new);
        if (!verifyFactor(record, code, challenge.userId())) {
            repository.incrementChallengeAttempt(challenge.id());
            throw new MfaAuthenticationException();
        }
        if (!repository.consumeChallenge(challenge.id())) throw new MfaAuthenticationException();
        UserRecord user = users.findById(challenge.userId())
                .filter(candidate -> "active".equals(candidate.status()))
                .orElseThrow(MfaAuthenticationException::new);
        if (tokens == null) throw new IllegalStateException("MFA session issuer 未配置");
        AuthSessionResponse response = issueSession(user);
        // MFA 二次验证通过即完成一次登录，累加登录次数。
        users.incrementLoginCount(user.id());
        return response;
    }

    private MfaRecord pendingRecord(String userId) {
        return repository.findByUserId(userId).filter(MfaRecord::isPending)
                .orElseThrow(MfaCodeInvalidException::new);
    }

    private boolean verifyFactor(MfaRecord record, String code, String userId) {
        if (validCode(code) && totp.matches(cipher.decrypt(record.secretCiphertext()), code, clock.instant())) return true;
        if (code == null || code.isBlank()) return false;
        for (MfaRecoveryCodeRecord recovery : repository.findUnusedRecoveryCodes(userId)) {
            if (passwords.matches(code, recovery.codeHash()) && repository.consumeRecoveryCode(recovery.id())) return true;
        }
        return false;
    }

    private AuthSessionResponse issueSession(UserRecord user) {
        String sessionId = AuthTokenService.newId("ses_");
        OffsetDateTime createdAt = now();
        SessionRecord placeholder = new SessionRecord(sessionId, user.id(), null,
                createdAt.plusDays(30), null, createdAt);
        String refresh = tokens.issueRefreshToken(placeholder);
        SessionRecord session = new SessionRecord(sessionId, user.id(), tokens.hashRefreshToken(refresh),
                placeholder.expiresAt(), null, createdAt);
        sessions.insert(session);
        return new AuthSessionResponse(tokens.issueAccessToken(user, session), refresh, "Bearer",
                tokens.accessTtlSeconds(), user.id());
    }

    private List<String> generateRecoveryCodes() {
        List<String> codes = new ArrayList<>(RECOVERY_CODE_COUNT);
        for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
            byte[] bytes = new byte[12];
            random.nextBytes(bytes);
            codes.add(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).toUpperCase(java.util.Locale.ROOT));
        }
        return codes;
    }

    private OffsetDateTime now() { return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC); }
    private static boolean validCode(String code) { return code != null && code.matches("\\d{6}"); }
}
