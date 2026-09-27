package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface MfaRepository {
    Optional<MfaRecord> findByUserId(String userId);
    MfaRecord replacePendingSetup(String userId, String ciphertext, OffsetDateTime expiresAt);
    void enable(String userId, OffsetDateTime enabledAt, List<String> codeHashes);
    List<MfaRecoveryCodeRecord> findUnusedRecoveryCodes(String userId);
    boolean consumeRecoveryCode(String recoveryCodeId);
    boolean consumeRecoveryCode(String userId, String codeHash);
    void disable(String userId);
    MfaChallengeRecord createChallenge(String userId, OffsetDateTime expiresAt);
    Optional<MfaChallengeRecord> findChallenge(String challengeId);
    boolean incrementChallengeAttempt(String challengeId);
    boolean consumeChallenge(String challengeId);
}
