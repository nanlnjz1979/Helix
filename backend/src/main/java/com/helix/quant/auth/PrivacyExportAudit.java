package com.helix.quant.auth;

public interface PrivacyExportAudit {
    void requested(String userId, String exportId, String scope);
}
