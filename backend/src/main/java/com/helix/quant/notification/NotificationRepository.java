package com.helix.quant.notification;

import java.util.Map;

public interface NotificationRepository {
    NotificationPage findPage(String userId, String cursor, int pageSize);

    boolean markRead(String userId, String notificationId);

    void insert(String id, String userId, String eventType, Map<String, Object> payload);
}
