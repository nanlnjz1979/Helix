package com.helix.quant.notification;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Service
public class NotificationService {
    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 200;

    private final NotificationRepository repository;

    public NotificationService(NotificationRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public NotificationPage list(String userId, String cursor, Integer pageSize) {
        requireUser(userId);
        int resolvedPageSize = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        if (resolvedPageSize < 1 || resolvedPageSize > MAX_PAGE_SIZE) {
            throw new NotificationValidationException("pageSize 必须在 1 到 200 之间");
        }
        return repository.findPage(userId, blankToNull(cursor), resolvedPageSize);
    }

    @Transactional
    public void markRead(String userId, String notificationId) {
        requireUser(userId);
        if (notificationId == null || notificationId.isBlank()) {
            throw new NotificationValidationException("通知标识缺失");
        }
        if (!repository.markRead(userId, notificationId)) {
            throw new NotificationNotFoundException("通知不存在或无权限");
        }
    }

    @Transactional
    public void publish(String userId, String eventType, Map<String, Object> payload) {
        requireUser(userId);
        if (eventType == null || eventType.isBlank()) {
            throw new NotificationValidationException("eventType 不能为空");
        }
        repository.insert("ntf_" + UUID.randomUUID().toString().replace("-", ""), userId, eventType, payload);
    }

    private void requireUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new NotificationValidationException("认证主体缺失");
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
