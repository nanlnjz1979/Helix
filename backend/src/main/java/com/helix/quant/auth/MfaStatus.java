package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * MFA 状态视图。
 * enabled 为 false 时 enabledAt 应为 null；enabledAt 为启用时刻（用于展示与审计）。
 */
public record MfaStatus(boolean enabled, OffsetDateTime enabledAt) {
}
