package com.helix.quant.auth;

import java.time.OffsetDateTime;

/**
 * 会话列表项视图：供「登录设备/会话管理」展示。
 * current 标记该会话是否为当前发起请求的会话；expiresAt 为会话过期时刻。
 */
public record SessionSummary(String id, boolean current, OffsetDateTime createdAt, OffsetDateTime expiresAt) {
}
