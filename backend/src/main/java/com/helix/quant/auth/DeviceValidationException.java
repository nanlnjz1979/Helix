package com.helix.quant.auth;

/** 设备注册参数校验失败（平台、安装 ID 等缺失或非法）抛出。 */
public class DeviceValidationException extends RuntimeException {
    public DeviceValidationException(String message) {
        super(message);
    }
}
