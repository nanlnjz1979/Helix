package com.helix.quant.notification;

/** 通知不存在或不属于当前用户时抛出，映射为 404（用「不存在」掩盖越权访问）。 */
public class NotificationNotFoundException extends RuntimeException {
    public NotificationNotFoundException(String message) {
        super(message);
    }
}
