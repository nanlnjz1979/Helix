package com.helix.quant.auth;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/security")
public class SecurityController {
    private final SessionService sessions;
    private final MfaService mfa;
    private final DeviceService devices;

    public SecurityController(SessionService sessions, MfaService mfa, DeviceService devices) {
        this.sessions = sessions;
        this.mfa = mfa;
        this.devices = devices;
    }

    @GetMapping
    public SecurityOverview get(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        return new SecurityOverview(principal.sessionId(),
                mfa.status(principal.userId()),
                sessions.list(principal.userId(), principal.sessionId()),
                devices.list(principal.userId()));
    }

    private static AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
