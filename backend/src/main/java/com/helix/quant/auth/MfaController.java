package com.helix.quant.auth;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class MfaController {
    private final MfaService service;

    public MfaController(MfaService service) { this.service = service; }

    @PostMapping("/me/mfa/setup")
    public ResponseEntity<MfaResponses.MfaSetupResponse> setup(Authentication authentication) {
        return ResponseEntity.status(201).body(service.setup(principal(authentication).userId()));
    }

    @PostMapping("/me/mfa/confirm")
    public MfaResponses.MfaEnabledResponse confirm(Authentication authentication,
                                                    @RequestBody MfaRequests.CodeRequest request) {
        return service.confirm(principal(authentication).userId(), request.code());
    }

    @DeleteMapping("/me/mfa")
    public ResponseEntity<Void> disable(Authentication authentication,
                                        @RequestBody MfaRequests.CodeRequest request) {
        service.disable(principal(authentication).userId(), request.code());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth/mfa/verify")
    public AuthSessionResponse verify(@RequestBody MfaRequests.ChallengeVerifyRequest request) {
        return service.verifyChallenge(request.challengeId(), request.code());
    }

    private static AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("认证失败");
        }
        return principal;
    }
}
