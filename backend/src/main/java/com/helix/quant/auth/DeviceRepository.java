package com.helix.quant.auth;

import java.util.List;
import java.util.Optional;

/**
 * 设备持久化端口。
 * upsert 以（用户 + 平台 + 安装 ID）为去重键，重复注册更新已有记录；
 * pushTokenHash 只存推送令牌哈希（不存明文）；findOwnerId 用于资源归属校验。
 */
public interface DeviceRepository {
    /** 按（用户、平台、安装 ID）新增或更新设备。 */
    RegisteredDevice upsert(String userId, String platform, String installationId, String pushTokenHash,
                            String appVersion, String notificationPermission);

    /** 查询用户当前有效（未撤销）的设备列表。 */
    List<RegisteredDevice> findActiveByUserId(String userId);

    /** 查询设备归属用户 ID，用于越权校验；不存在返回空。 */
    Optional<String> findOwnerId(String deviceId);

    /** 撤销（停用）指定设备。 */
    void revoke(String deviceId);
}
