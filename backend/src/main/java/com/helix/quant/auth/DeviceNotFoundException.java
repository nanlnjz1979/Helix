package com.helix.quant.auth;

/** 设备不存在或不属于当前用户时抛出（两者共用同一异常以免越权探测他人设备）。 */
public class DeviceNotFoundException extends RuntimeException {
    public DeviceNotFoundException(String deviceId) {
        super(deviceId);
    }
}
