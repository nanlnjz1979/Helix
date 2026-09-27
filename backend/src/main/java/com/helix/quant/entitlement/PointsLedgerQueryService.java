package com.helix.quant.entitlement;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PointsLedgerQueryService {
    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 200;

    private final PointsLedgerQueryRepository repository;

    public PointsLedgerQueryService(PointsLedgerQueryRepository repository) {
        this.repository = repository;
    }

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

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
