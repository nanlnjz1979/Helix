package com.helix.quant.admin;

import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * 管理端策略读取服务：校验查询参数并委托仓库。
 *
 * <p>只读——不提供任何编辑/删除/审核入口（策略不需要审核）。</p>
 */
@Service
public class AdminStrategyService {
    private static final Set<String> STATUSES = Set.of("draft", "active", "archived");

    private final AdminStrategyRepository repository;

    public AdminStrategyService(AdminStrategyRepository repository) {
        this.repository = repository;
    }

    /** 分页列全平台策略；pageSize 缺省 50、上限 100，状态走白名单。 */
    public AdminStrategyPage list(AdminStrategyQuery query) {
        if (query == null) {
            throw new AdminStrategyValidationException("策略查询不能为空");
        }
        int page = query.page() <= 0 ? 1 : query.page();
        int pageSize = query.pageSize() <= 0 ? 50 : query.pageSize();
        if (pageSize > 100) {
            throw new AdminStrategyValidationException("pageSize 不能超过 100");
        }
        String status = trim(query.status());
        if (status != null && !STATUSES.contains(status)) {
            throw new AdminStrategyValidationException("不支持的策略状态: " + query.status());
        }
        return repository.findPage(new AdminStrategyQuery(trim(query.q()), status, trim(query.categoryId()),
                query.includeDescendants(), page, pageSize));
    }

    /** 只读详情；不存在或已软删除抛 404。 */
    public AdminStrategyDetail get(String strategyId) {
        String id = trim(strategyId);
        if (id == null) {
            throw new AdminStrategyValidationException("策略 ID 不能为空");
        }
        return repository.findById(id)
                .orElseThrow(() -> new AdminStrategyNotFoundException("策略不存在或已删除"));
    }

    private String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
