package com.helix.quant.auth;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * MFA 持久化端口：配置、恢复码与二次验证挑战。
 * 恢复码只存哈希且一次性消费；挑战按 attemptCount 限次，超限作废（防暴力枚举）。
 */
public interface MfaRepository {
    /** 按用户查询 MFA 配置。 */
    Optional<MfaRecord> findByUserId(String userId);
    /** 重置为 pending 配置并写入新的密钥密文与失效时刻（覆盖未完成的旧 setup）。 */
    MfaRecord replacePendingSetup(String userId, String ciphertext, OffsetDateTime expiresAt);
    /** 启用 MFA，并一次性写入恢复码哈希列表。 */
    void enable(String userId, OffsetDateTime enabledAt, List<String> codeHashes);
    /** 查询用户未使用的恢复码。 */
    List<MfaRecoveryCodeRecord> findUnusedRecoveryCodes(String userId);
    /** 按恢复码记录 ID 原子消费，返回是否成功。 */
    boolean consumeRecoveryCode(String recoveryCodeId);
    /** 按用户 + 恢复码哈希原子消费，返回是否成功。 */
    boolean consumeRecoveryCode(String userId, String codeHash);
    /** 停用 MFA 并清理配置。 */
    void disable(String userId);
    /** 创建二次验证挑战。 */
    MfaChallengeRecord createChallenge(String userId, OffsetDateTime expiresAt);
    /** 按 ID 查询挑战。 */
    Optional<MfaChallengeRecord> findChallenge(String challengeId);
    /** 挑战尝试次数 +1，返回是否成功。 */
    boolean incrementChallengeAttempt(String challengeId);
    /** 原子消费挑战，返回是否成功。 */
    boolean consumeChallenge(String challengeId);
}
