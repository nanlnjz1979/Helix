package com.helix.quant.backtest;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 回测持仓仓储。
 *
 * <p>默认方法提供「未启用明细持久化」的降级实现：{@link #hasSnapshots} 返回 false、
 * {@link #replaceForRun} 为空操作，供尚未开启规范化持仓落库的部署使用。</p>
 */
public interface BacktestPositionRepository {
    Optional<BacktestPositionSnapshot> findSnapshot(String runId, String ownerId, LocalDate date);

    /**
     * 按标的取回逐日持仓序列（只含日期/数量/市值）。
     *
     * <p>用于在净值图上叠加个股价格线：{@code marketValue / quantity} 即当日收盘价。
     * 缺省返回空序列，供未启用持仓落库的部署降级。</p>
     */
    default List<BacktestSymbolPosition> findBySymbol(String runId, String ownerId, String symbol) {
        return List.of();
    }

    default boolean hasSnapshots(String runId) {
        return false;
    }

    default void replaceForRun(String runId, String ownerId, List<BacktestPositionDetail> items) {
        // Optional for deployments that have not enabled normalized detail persistence yet.
    }
}
