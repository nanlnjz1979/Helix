package com.helix.quant.admin;

public record AdminUserQuery(
        String q,
        String status,
        String role,
        String mfa,
        String cursor,
        int pageSize) {
}
