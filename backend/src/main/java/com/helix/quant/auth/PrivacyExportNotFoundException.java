package com.helix.quant.auth;

public class PrivacyExportNotFoundException extends RuntimeException {
    public PrivacyExportNotFoundException() {
        super("隐私导出不存在或已失效");
    }
}
