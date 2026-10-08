package com.helix.quant.backtest;

import java.util.List;
import java.util.Optional;

/**
 * 回测产物元数据仓储。
 *
 * <p>{@link #saveIfAbsent} 以 (runId, name) 为幂等键，已存在则返回 false（不覆盖）；
 * 查询按运行维度返回。</p>
 */
public interface BacktestArtifactRepository {
    /** 幂等写入：不存在时插入并返回 true，已存在返回 false。 */
    boolean saveIfAbsent(BacktestArtifact artifact);
    Optional<BacktestArtifact> findByRunAndName(String runId, String name);
    List<BacktestArtifact> findByRun(String runId);
}
