package com.helix.quant.auth;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 会话管理入口：列出当前用户会话、撤销指定会话、撤销全部会话。
 * 所有操作以当前登录用户为界，仅能操作自己的会话（归属校验在 SessionService 内）。
 */
@RestController
@RequestMapping("/api/v1/sessions")
public class SessionController {
    private final SessionService service;

    public SessionController(SessionService service) {
        this.service = service;
    }

    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Void> revoke(Authentication authentication, @PathVariable String sessionId) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        service.revoke(principal.userId(), sessionId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public java.util.List<SessionSummary> list(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        return service.list(principal.userId(), principal.sessionId());
    }

    @DeleteMapping
    public ResponseEntity<Void> revokeAll(Authentication authentication) {
        AuthPrincipal principal = principal(authentication);
        service.revokeAll(principal.userId());
        return ResponseEntity.noContent().build();
    }

    private static AuthPrincipal principal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
