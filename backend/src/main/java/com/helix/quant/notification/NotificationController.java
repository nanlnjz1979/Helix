package com.helix.quant.notification;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public NotificationPage list(Authentication authentication,
                                 @RequestParam(required = false) String cursor,
                                 @RequestParam(required = false) Integer pageSize) {
        return service.list(userId(authentication), cursor, pageSize);
    }

    @PostMapping("/{notificationId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(Authentication authentication, @PathVariable String notificationId) {
        service.markRead(userId(authentication), notificationId);
    }

    private String userId(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal.userId();
    }
}
