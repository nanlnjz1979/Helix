package com.helix.quant.auth;

import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import com.helix.quant.system.Ids;

/**
 * DeviceRepository 的 JDBC 实现（表 devices）。
 * upsert 以唯一键 (user_id, installation_id) 冲突更新，并在重新注册时清空 revoked_at 以复活设备；
 * 查询与撤销均以 revoked_at IS NULL 为有效条件。
 */
@Repository
public class JdbcDeviceRepository implements DeviceRepository {
    private final JdbcOperations jdbc;

    public JdbcDeviceRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public RegisteredDevice upsert(String userId, String platform, String installationId, String pushTokenHash,
                                   String appVersion, String notificationPermission) {
        String deviceId = Ids.generate("dev_");
        jdbc.update("INSERT INTO devices "
                        + "(id, user_id, platform, installation_id, push_token_hash, app_version, notification_permission) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (user_id, installation_id) DO UPDATE SET platform = EXCLUDED.platform, "
                        + "push_token_hash = EXCLUDED.push_token_hash, app_version = EXCLUDED.app_version, "
                        + "notification_permission = EXCLUDED.notification_permission, updated_at = CURRENT_TIMESTAMP, revoked_at = NULL",
                deviceId, userId, platform, installationId, pushTokenHash, appVersion, notificationPermission);
        return jdbc.query("SELECT id, platform, installation_id, app_version, notification_permission, registered_at, updated_at "
                        + "FROM devices WHERE user_id = ? AND installation_id = ?",
                this::map, userId, installationId).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("设备注册结果不存在"));
    }

    @Override
    public List<RegisteredDevice> findActiveByUserId(String userId) {
        return jdbc.query("SELECT id, platform, installation_id, app_version, notification_permission, registered_at, updated_at "
                        + "FROM devices WHERE user_id = ? AND revoked_at IS NULL ORDER BY updated_at DESC, id",
                this::map, userId);
    }

    @Override
    public Optional<String> findOwnerId(String deviceId) {
        return jdbc.query("SELECT user_id FROM devices WHERE id = ?", (rs, rowNum) -> rs.getString("user_id"), deviceId)
                .stream().findFirst();
    }

    @Override
    public void revoke(String deviceId) {
        jdbc.update("UPDATE devices SET revoked_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE id = ? AND revoked_at IS NULL", deviceId);
    }

    private RegisteredDevice map(ResultSet rs, int rowNum) throws SQLException {
        return new RegisteredDevice(rs.getString("id"), rs.getString("platform"),
                rs.getString("installation_id"), rs.getString("app_version"),
                rs.getString("notification_permission"), rs.getObject("registered_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class));
    }
}
