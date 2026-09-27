package com.helix.quant.auth;

public final class MfaRequests {
    private MfaRequests() {}

    public record CodeRequest(String code) {}
    public record ChallengeVerifyRequest(String challengeId, String code) {}
}
