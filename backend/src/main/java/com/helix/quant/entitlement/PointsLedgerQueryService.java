package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 积分流水查询的入参校验与分页编排。
 *
 * <p>负责认证主体非空校验、页大小默认值与范围约束（1~200），并将空 cursor 归一为 null。</p>
 */
@Service
public class PointsLedgerQueryService {
    // 未指定时的默认页大小与允许的最大页大小
    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 200;

    private final PointsLedgerQueryRepository repository;

    public PointsLedgerQueryService(PointsLedgerQueryRepository repository) {
        this.repository = repository;
    }

    /** 校验入参并返回一页流水；pageSize 为空取默认值，越界抛校验异常。 */
    @Transactional(readOnly = true)
    public PointsLedgerPage list(String userId, String cursor, Integer pageSize) {
        if (userId == null || userId.isBlank()) {
            throw new PointsLedgerValidationException("认证主体缺失");
        }
        int resolvedPageSize = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        if (resolvedPageSize < 1 || resolvedPageSize > MAX_PAGE_SIZE) {
            throw new PointsLedgerValidationException("pageSize 必须在 1 到 200 之间");
        }
        return repository.findPage(userId, blankToNull(cursor), resolvedPageSize);
    }

    /** 空字符串归一为 null（表示无游标）。 */
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
