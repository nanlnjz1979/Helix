package com.helix.quant.auth;

/** 隐私导出记录不存在、已过期或不属于当前用户时抛出（合并原因以免越权探测）。 */
public class PrivacyExportNotFoundException extends RuntimeException {
    public PrivacyExportNotFoundException() {
        super("隐私导出不存在或已失效");
    }
}
