package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 隐私导出请求的响应视图。
 * status 为导出状态标识；expiresAt 为下载链接失效时刻；downloadUrl 为一次性下载地址。
 */
public record PrivacyExportResponse(String exportId, String scope, String status,
                                    OffsetDateTime expiresAt, String downloadUrl) {
}
