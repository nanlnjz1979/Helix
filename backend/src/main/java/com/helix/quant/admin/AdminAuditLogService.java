package com.helix.quant.admin;

import org.springframework.stereotype.Service;

/** 审计日志查询服务。 */
@Service
public class AdminAuditLogService {
    private final AdminAuditLogRepository repository;

    public AdminAuditLogService(AdminAuditLogRepository repository) {
        this.repository = repository;
    }

    /** 查询审计日志：limit 缺省 50、并夹紧到 [1,100]；action/resourceType 空白归一化为不过滤。 */
    public AdminAuditLogPage get(Integer requestedLimit, String requestedAction, String requestedResourceType) {
        int limit = requestedLimit == null ? 50 : Math.max(1, Math.min(requestedLimit, 100));
        String action = normalize(requestedAction);
        String resourceType = normalize(requestedResourceType);
        return repository.find(limit, action, resourceType);
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }
}
