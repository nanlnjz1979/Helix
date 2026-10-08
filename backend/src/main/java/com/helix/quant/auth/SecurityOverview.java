package com.helix.quant.auth;

import java.util.List;

/**
 * 安全总览视图：聚合 MFA 状态、活跃会话与已注册设备，供「账号安全」页一次性展示。
 * currentSessionId 用于在会话列表中标记当前会话。
 */
public record SecurityOverview(
        String currentSessionId,
        MfaStatus mfa,
        List<SessionSummary> sessions,
        List<RegisteredDevice> devices) {
}
