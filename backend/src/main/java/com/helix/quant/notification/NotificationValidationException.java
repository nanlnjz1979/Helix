package com.helix.quant.notification;

/** 通知入参校验失败（如 pageSize 越界、游标非法、payload 无法序列化）时抛出，映射为 400。 */
public class NotificationValidationException extends RuntimeException {
    public NotificationValidationException(String message) {
        super(message);
    }
}
