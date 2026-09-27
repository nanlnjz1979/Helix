package com.helix.quant.auth;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth/password")
public class PasswordChangeController {
    private final PasswordChangeService service;

    public PasswordChangeController(PasswordChangeService service) { this.service = service; }

    @PostMapping("/change")
    public AuthSessionResponse change(@RequestBody PasswordChangeRequest request) {
        return service.change(request.challengeId(), request.newPassword());
    }

    public record PasswordChangeRequest(String challengeId, String newPassword) {}
}
