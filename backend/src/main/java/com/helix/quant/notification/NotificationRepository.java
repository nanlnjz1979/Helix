package com.helix.quant.notification;

public interface NotificationRepository {
    NotificationPage findPage(String userId, String cursor, int pageSize);

    boolean markRead(String userId, String notificationId);
}
