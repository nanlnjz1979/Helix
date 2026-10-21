package com.helix.quant.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/**
 * 认证入口：注册、登录、刷新令牌。
 * 登录可能返回多种结果：直接下发会话（200），或要求先完成 MFA / 强制改密（202，携带挑战信息）。
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService service;
    private final LoginAttemptLimiter loginAttempts;
    public AuthController(AuthService service, LoginAttemptLimiter loginAttempts) {
        this.service = service;
        this.loginAttempts = loginAttempts;
    }
    /** 注册新账号；成功返回 201 与会话（或邮箱验证等中间态响应）。 */
    @PostMapping("/register") public ResponseEntity<AuthSessionResponse> register(@RequestBody Credentials request) { return ResponseEntity.status(201).body(service.register(request.email(), request.password())); }
    /** 登录：需要 MFA 或强制改密时返回 202 中间态响应，否则返回 200 会话。 */
    @PostMapping("/login") public ResponseEntity<?> login(@RequestBody Credentials request, HttpServletRequest http) {
        // 限速放在校验口令之前：超限时不再跑 BCrypt，既省 CPU 也让爆破拿不到时间信号。
        String clientIp = http.getRemoteAddr();
        loginAttempts.requireAllowed(request.email(), clientIp);
        AuthSessionResponse response;
        try {
            response = service.login(request.email(), request.password());
        } catch (AuthenticationFailureException failure) {
            loginAttempts.recordFailure(request.email(), clientIp);
            throw failure;
        }
        loginAttempts.clear(request.email(), clientIp);
        if (response instanceof MfaChallengeResponse || response instanceof PasswordChangeRequiredResponse) {
            return ResponseEntity.status(202).body(response);
        }
        return ResponseEntity.ok(response);
    }
    /** 用刷新令牌换取新的访问/刷新令牌。 */
    @PostMapping("/refresh") public AuthSessionResponse refresh(@RequestBody RefreshRequest request) { return service.refresh(request.refreshToken()); }
    /** 账号密码请求体。 */
    public record Credentials(String email, String password) {}
    /** 刷新令牌请求体。 */
    public record RefreshRequest(String refreshToken) {}
}
