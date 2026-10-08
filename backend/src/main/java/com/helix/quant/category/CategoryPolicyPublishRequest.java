package com.helix.quant.category;

/**
 * 策略发布请求。
 *
 * @param policyVersionId 待发布的策略版本 ID
 * @param idempotencyKey  幂等键（可来自请求头或请求体，请求头优先）
 * @param reason          发布理由，≤500 字符
 */
public record CategoryPolicyPublishRequest(
        String policyVersionId,
        String idempotencyKey,
        String reason) {
}
