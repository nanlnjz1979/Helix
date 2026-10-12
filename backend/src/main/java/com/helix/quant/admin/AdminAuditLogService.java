package com.helix.quant.admin;

import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/** 审计日志查询服务。 */
@Service
public class AdminAuditLogService {
    private final AdminAuditLogRepository repository;

    public AdminAuditLogService(AdminAuditLogRepository repository) {
        this.repository = repository;
    }

    /**
     * 查询审计日志。
     *
     * <p>limit 缺省 50 并夹紧到 [1,100]，offset 缺省 0 且不小于 0；action/resourceType 空白归一化为不过滤；
     * 时间范围两端都为 null 时表示不限。from 晚于 to 时自动交换，避免用户把区间选反得到空结果。</p>
     */
    public AdminAuditLogPage get(Integer requestedLimit, Integer requestedOffset, String requestedAction,
                                 String requestedResourceType, OffsetDateTime from, OffsetDateTime to) {
        int limit = requestedLimit == null ? 50 : Math.max(1, Math.min(requestedLimit, 100));
        int offset = requestedOffset == null ? 0 : Math.max(0, requestedOffset);
        String action = normalize(requestedAction);
        String resourceType = normalize(requestedResourceType);
        OffsetDateTime lower = from;
        OffsetDateTime upper = to;
        if (lower != null && upper != null && lower.isAfter(upper)) {
            lower = to;
            upper = from;
        }
        return repository.find(limit, offset, action, resourceType, lower, upper);
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }
}
