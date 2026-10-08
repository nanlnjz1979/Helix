package com.helix.quant.notification;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import com.helix.quant.system.Ids;

/**
 * 站内通知服务：按用户查询/标记已读，并供其他模块发布通知。
 *
 * <p>所有入口都要求非空 userId（越权隔离的根基）；分页采用游标（cursor）方式，pageSize 限制在
 * 1~{@link #MAX_PAGE_SIZE}。通知内容在仓储层按事件类型做字段白名单过滤后才对外暴露。</p>
 */
@Service
public class NotificationService {
    // 未指定 pageSize 时的默认页大小。
    private static final int DEFAULT_PAGE_SIZE = 50;
    // 单页最大条数，防止一次拉取过多。
    private static final int MAX_PAGE_SIZE = 200;

    private final NotificationRepository repository;

    public NotificationService(NotificationRepository repository) {
        this.repository = repository;
    }

    /** 分页查询当前用户的通知；pageSize 越界抛 {@link NotificationValidationException}。 */
    @Transactional(readOnly = true)
    public NotificationPage list(String userId, String cursor, Integer pageSize) {
        requireUser(userId);
        int resolvedPageSize = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        if (resolvedPageSize < 1 || resolvedPageSize > MAX_PAGE_SIZE) {
            throw new NotificationValidationException("pageSize 必须在 1 到 200 之间");
        }
        return repository.findPage(userId, blankToNull(cursor), resolvedPageSize);
    }

    /** 将通知标记为已读；通知不存在或不属于该用户时抛 {@link NotificationNotFoundException}。 */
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

    /** 发布一条通知给指定用户（ID 由 {@link Ids} 生成）。供其他模块内部调用，非对外接口。 */
    @Transactional
    public void publish(String userId, String eventType, Map<String, Object> payload) {
        requireUser(userId);
        if (eventType == null || eventType.isBlank()) {
            throw new NotificationValidationException("eventType 不能为空");
        }
        repository.insert(Ids.generate("ntf_"), userId, eventType, payload);
    }

    // 所有操作的越权防线：userId 为空即拒绝。
    private void requireUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new NotificationValidationException("认证主体缺失");
        }
    }

    // 空白游标归一为 null，表示从头开始分页。
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
