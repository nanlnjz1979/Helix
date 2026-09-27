package com.helix.quant.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth/password")
public class PasswordResetController {
    private final PasswordResetService service;

    public PasswordResetController(PasswordResetService service) {
        this.service = service;
    }

    @PostMapping("/reset-request")
    public ResponseEntity<Void> requestReset(@RequestBody PasswordResetRequest request,
                                             HttpServletRequest httpRequest) {
        service.requestReset(request.email(), httpRequest.getRemoteAddr());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/reset")
    public ResponseEntity<Void> reset(@RequestBody PasswordResetCompletion request) {
        service.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    public record PasswordResetRequest(String email) {}
    public record PasswordResetCompletion(String token, String newPassword) {}
}
