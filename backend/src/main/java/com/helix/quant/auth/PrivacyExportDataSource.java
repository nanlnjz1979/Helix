package com.helix.quant.auth;

public interface PrivacyExportDataSource {
    PrivacyExportData load(String userId, String currentSessionId);
}
