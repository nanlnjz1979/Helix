package com.helix.quant.auth;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 强制/主动改密入口。
 * 改密以 challengeId（改密挑战）而非当前登录态为准，成功后返回新的会话响应。
 */
@RestController
@RequestMapping("/api/v1/auth/password")
public class PasswordChangeController {
    private final PasswordChangeService service;

    public PasswordChangeController(PasswordChangeService service) { this.service = service; }

    /** 提交改密：校验并消费 challengeId，设置新口令。 */
    @PostMapping("/change")
    public AuthSessionResponse change(@RequestBody PasswordChangeRequest request) {
        return service.change(request.challengeId(), request.newPassword());
    }

    /** 改密请求体：challengeId 为改密挑战标识，newPassword 为明文新口令（仅传输，不落库）。 */
    public record PasswordChangeRequest(String challengeId, String newPassword) {}
}
