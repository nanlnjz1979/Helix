package com.helix.quant.strategy;

/**
 * 策略持久化契约。
 *
 * <p>所有查询均以 {@code ownerId} 作为资源归属过滤条件，方法名后缀 {@code ByOwner}
 * 即表示"仅返回属于该 owner 的策略"，用于越权防护。</p>
 */
public interface StrategyRepository {
    /** 按归属人分页查询策略摘要（附最近一次成功回测指标），按更新时间倒序。 */
    StrategyPage findByOwner(String ownerId, int pageSize);

    /** 查询归属人名下某策略的详情；不存在或非本人所有时由实现抛出 {@link StrategyNotFoundException}。 */
    StrategyDetail findDetailByOwner(String ownerId, String strategyId);

    /** 创建策略及其 1 号版本；{@code codeHash} 由上层计算后传入。 */
    StrategyCreated create(String ownerId, CreateStrategyRequest request, String codeHash);

    /** 从模板版本派生出新策略，记录 {@code templateVersionId} 作为来源。 */
    StrategyCreated createFromTemplate(String ownerId, CreateStrategyRequest request, String templateVersionId,
                                       String codeHash);

    /** 列出策略的全部历史版本，按版本号倒序。 */
    StrategyVersionPage findVersionsByOwner(String ownerId, String strategyId);

    /** 更新策略：追加一个新版本并把当前版本指针切到该版本。 */
    StrategyUpdated update(String ownerId, String strategyId, UpdateStrategyRequest request, String codeHash);

    /** 软删除策略（置 {@code deleted_at}），保留历史数据与版本。 */
    void softDelete(String ownerId, String strategyId);

    /**
     * 覆盖策略的分类归属：先清空再按给定 ID 重建（空列表即清空）。
     *
     * <p>只写 {@code strategy_category_assignments}。调用方必须已确认该策略归属 {@code actorId}；
     * 只会关联到可见（public）分类，分类不存在或不可用时抛 {@link StrategyValidationException}。</p>
     */
    void replaceCategories(String strategyId, java.util.List<String> categoryIds, String actorId);
}
