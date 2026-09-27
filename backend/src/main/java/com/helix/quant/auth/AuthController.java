package com.helix.quant.auth;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService service;
    public AuthController(AuthService service) { this.service = service; }
    @PostMapping("/register") public ResponseEntity<AuthSessionResponse> register(@RequestBody Credentials request) { return ResponseEntity.status(201).body(service.register(request.email(), request.password())); }
    @PostMapping("/login") public ResponseEntity<?> login(@RequestBody Credentials request) {
        AuthSessionResponse response = service.login(request.email(), request.password());
        if (response instanceof MfaChallengeResponse || response instanceof PasswordChangeRequiredResponse) {
            return ResponseEntity.status(202).body(response);
        }
        return ResponseEntity.ok(response);
    }
    @PostMapping("/refresh") public AuthSessionResponse refresh(@RequestBody RefreshRequest request) { return service.refresh(request.refreshToken()); }
    public record Credentials(String email, String password) {}
    public record RefreshRequest(String refreshToken) {}
}
