package com.helix.quant.admin;

/**
 * 管理端策略列表查询条件。
 *
 * @param q                  名称模糊匹配（大小写不敏感）
 * @param status             精确匹配策略状态（draft/active/archived）
 * @param categoryId         按分类筛选
 * @param includeDescendants {@code true} 时分类筛选含**全部子分类**（前端树形筛选用 true）；默认只匹配直接归属
 * @param page               页码，1-based
 * @param pageSize           每页条数
 */
public record AdminStrategyQuery(String q, String status, String categoryId, boolean includeDescendants,
                                 int page, int pageSize) {

    /** 兼容构造：默认只匹配直接归属（不含子分类）。 */
    public AdminStrategyQuery(String q, String status, String categoryId, int page, int pageSize) {
        this(q, status, categoryId, false, page, pageSize);
    }
}
