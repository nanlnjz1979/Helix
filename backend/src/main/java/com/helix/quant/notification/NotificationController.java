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

/**
 * 站内通知 REST 接口。所有端点都从认证主体取用户 ID，主体缺失时抛
 * {@link AuthenticationFailureException}（由异常处理器映射为 401）。
 */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    // 游标分页列表；cursor/pageSize 均可选，缺省由 service 决定。
    @GetMapping
    public NotificationPage list(Authentication authentication,
                                 @RequestParam(required = false) String cursor,
                                 @RequestParam(required = false) Integer pageSize) {
        return service.list(userId(authentication), cursor, pageSize);
    }

    // 标记已读，成功无响应体（204）。
    @PostMapping("/{notificationId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(Authentication authentication, @PathVariable String notificationId) {
        service.markRead(userId(authentication), notificationId);
    }

    // 从认证主体取用户 ID；缺失或类型不符视为未认证。
    private String userId(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal.userId();
    }
}
