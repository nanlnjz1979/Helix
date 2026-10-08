package com.helix.quant.entitlement;

/**
 * 发布计费规则草稿的可选请求体。
 *
 * @param reason 发布理由，写入审计日志；可为空
 */
public record AdminPointsPricingPublishRequest(String reason) {
}
