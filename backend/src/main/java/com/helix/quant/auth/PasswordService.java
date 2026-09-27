package com.helix.quant.auth;

public interface PasswordService {
    String hash(String rawPassword);
    boolean matches(String rawPassword, String passwordHash);
}
