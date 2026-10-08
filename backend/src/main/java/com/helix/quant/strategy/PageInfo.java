package com.helix.quant.strategy;

/**
 * 列表分页元信息，随分页查询结果一并返回。
 *
 * <p>注意：当前各仓储实现仅用 LIMIT 截断，尚未启用游标分页，
 * 因此实际返回的 {@code nextCursor} 恒为 {@code null}、{@code hasNext} 恒为 {@code false}，
 * {@code total} 表示本次返回的条数而非全量总数。</p>
 *
 * @param nextCursor 下一页游标，无更多数据时为 {@code null}
 * @param hasNext    是否还有下一页
 * @param pageSize   本次请求生效的页大小
 * @param total      本次返回的记录条数
 */
public record PageInfo(String nextCursor, boolean hasNext, int pageSize, long total) {
}
