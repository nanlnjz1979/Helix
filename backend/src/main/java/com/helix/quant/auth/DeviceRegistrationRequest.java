package com.helix.quant.auth;

/**
 * 设备注册/更新请求体。
 * installationId 为客户端安装实例的唯一标识（同一用户+平台下的去重键）；
 * pushToken 为推送令牌，可能为空；notificationPermission 记录系统通知授权状态。
 */
public record DeviceRegistrationRequest(
        String platform,
        String installationId,
        String pushToken,
        String appVersion,
        String notificationPermission) {
}
