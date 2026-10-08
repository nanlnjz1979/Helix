package com.helix.quant.entitlement;

/** 积分流水查询的持久化边界（游标分页）。 */
public interface PointsLedgerQueryRepository {
    /**
     * 按游标查询某用户的积分流水页。
     *
     * @param cursor   null 表示第一页；否则为上一页返回的 nextCursor
     * @param pageSize 页大小
     */
    PointsLedgerPage findPage(String userId, String cursor, int pageSize);
}
