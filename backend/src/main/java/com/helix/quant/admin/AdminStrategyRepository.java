package com.helix.quant.admin;

import java.util.Optional;

/** 管理端策略读取端口。 */
public interface AdminStrategyRepository {
    /** 按查询条件分页列出**全平台**未删除策略。 */
    AdminStrategyPage findPage(AdminStrategyQuery query);

    /** 只读详情；不存在或已软删除返回空。 */
    Optional<AdminStrategyDetail> findById(String strategyId);
}
