package com.helix.quant.auth;

/**
 * MFA 相关请求体集合（仅作反序列化载体，无行为）。
 * 集中定义以免与响应 DTO 混杂；构造器私有，禁止实例化。
 */
public final class MfaRequests {
    private MfaRequests() {}

    public record CodeRequest(String code) {}
    public record ChallengeVerifyRequest(String challengeId, String code) {}
}
