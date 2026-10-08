package com.helix.quant.notification;

import java.util.Map;

/** 通知仓储抽象：游标分页查询、标记已读与插入。 */
public interface NotificationRepository {
    /** 按 (created_at, id) 倒序游标分页；cursor 为 null 时取第一页。 */
    NotificationPage findPage(String userId, String cursor, int pageSize);

    /** 将指定用户的通知标记为已读；返回该通知是否存在（用于区分「已读」与「不存在」）。 */
    boolean markRead(String userId, String notificationId);

    /** 插入通知（按 id 幂等，重复插入静默忽略）。 */
    void insert(String id, String userId, String eventType, Map<String, Object> payload);
}
