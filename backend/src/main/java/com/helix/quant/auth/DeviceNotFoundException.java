package com.helix.quant.auth;

public class DeviceNotFoundException extends RuntimeException {
    public DeviceNotFoundException(String deviceId) {
        super(deviceId);
    }
}
