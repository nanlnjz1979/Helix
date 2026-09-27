package com.helix.quant.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth/email")
public class EmailVerificationController {
    private final EmailVerificationService service;

    public EmailVerificationController(EmailVerificationService service) {
        this.service = service;
    }

    @PostMapping("/verification-request")
    public ResponseEntity<Void> requestVerification(@RequestBody EmailRequest request,
                                                    HttpServletRequest httpRequest) {
        service.request(request == null ? null : request.email(), httpRequest.getRemoteAddr());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/verify")
    public ResponseEntity<Void> verify(@RequestBody VerificationRequest request) {
        service.verify(request == null ? null : request.token());
        return ResponseEntity.noContent().build();
    }

    public record EmailRequest(String email) {}
    public record VerificationRequest(String token) {}
}
