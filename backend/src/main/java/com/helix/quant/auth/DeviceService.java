package com.helix.quant.auth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.helix.quant.entitlement.PermissionDeniedException;

/**
 * 设备注册与管理服务。
 * 平台取值限定为 IOS/ANDROID/MINI_PROGRAM/WEB；推送令牌只存 SHA-256 哈希（不存明文）；
 * 撤销前校验设备归属，防止越权操作他人设备。
 */
@Service
public class DeviceService {
    // 允许的设备平台白名单；入库前统一转大写再比对。
    private static final Set<String> PLATFORMS = Set.of("IOS", "ANDROID", "MINI_PROGRAM", "WEB");
    private final DeviceRepository repository;

    public DeviceService(DeviceRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public RegisteredDevice register(String userId, DeviceRegistrationRequest request) {
        if (userId == null || userId.isBlank()) throw new AuthenticationFailureException("请先登录后继续");
        if (request == null) throw new DeviceValidationException("设备注册请求不能为空");
        String platform = required(request.platform(), "设备平台不能为空").toUpperCase(Locale.ROOT);
        if (!PLATFORMS.contains(platform)) throw new DeviceValidationException("设备平台不受支持");
        String installationId = bounded(request.installationId(), "安装标识", 200);
        String appVersion = bounded(request.appVersion(), "应用版本", 80);
        String permission = optionalBounded(request.notificationPermission(), "通知权限", 40);
        String pushTokenHash = request.pushToken() == null || request.pushToken().isBlank()
                ? null : sha256(request.pushToken());
        return repository.upsert(userId, platform, installationId, pushTokenHash, appVersion, permission);
    }

    @Transactional(readOnly = true)
    public List<RegisteredDevice> list(String userId) {
        requireUser(userId);
        return repository.findActiveByUserId(userId);
    }

    @Transactional
    public void revoke(String userId, String deviceId) {
        requireUser(userId);
        if (deviceId == null || deviceId.isBlank()) throw new DeviceNotFoundException(deviceId);
        String ownerId = repository.findOwnerId(deviceId)
                .orElseThrow(() -> new DeviceNotFoundException(deviceId));
        if (!userId.equals(ownerId)) throw new PermissionDeniedException("DEVICE_REVOKE");
        repository.revoke(deviceId);
    }

    private void requireUser(String userId) {
        if (userId == null || userId.isBlank()) throw new AuthenticationFailureException("请先登录后继续");
    }

    private String required(String value, String label) {
        if (value == null || value.isBlank()) throw new DeviceValidationException(label + "不能为空");
        return value.trim();
    }

    private String bounded(String value, String label, int max) {
        String normalized = required(value, label);
        if (normalized.length() > max) throw new DeviceValidationException(label + "不能超过" + max + "个字符");
        return normalized;
    }

    private String optionalBounded(String value, String label, int max) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim();
        if (normalized.length() > max) throw new DeviceValidationException(label + "不能超过" + max + "个字符");
        return normalized;
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }
}
