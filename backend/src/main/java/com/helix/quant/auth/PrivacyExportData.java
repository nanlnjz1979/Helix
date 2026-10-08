package com.helix.quant.auth;

import java.util.List;

/**
 * 一次隐私导出的聚合数据快照，序列化后写入 PrivacyExport.payloadJson。
 * 仅含用户本人数据；user 中的敏感字段须在序列化前脱敏。
 */
public record PrivacyExportData(UserRecord user, MfaStatus mfa,
                                List<SessionSummary> sessions,
                                List<RegisteredDevice> devices) {
}
