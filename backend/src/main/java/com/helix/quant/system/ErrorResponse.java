package com.helix.quant.system;

/**
 * 统一错误响应。
 *
 * @param code    机器可读的错误码（大写下划线）
 * @param message 人类可读的说明
 * @param traceId 随机请求追踪 ID，便于与日志关联
 */
public record ErrorResponse(String code, String message, String traceId) {
}
