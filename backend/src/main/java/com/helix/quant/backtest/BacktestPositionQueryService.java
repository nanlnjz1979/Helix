package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * 回测持仓查询服务。
 *
 * <p>查询指定日期持仓快照；无该日数据时返回空快照，并根据该运行是否已有任何快照决定是否
 * 提示「未启用持仓输出」。</p>
 */
@Service
public class BacktestPositionQueryService {
    private static final String NO_POSITION_OUTPUT = "当前回测未启用持仓输出";

    private final BacktestRunRepository runs;
    private final BacktestPositionRepository positions;

    public BacktestPositionQueryService(BacktestRunRepository runs, BacktestPositionRepository positions) {
        this.runs = runs;
        this.positions = positions;
    }

    /**
     * 查询持仓快照。
     *
     * @param date 目标日期；为 null 时返回最新一日
     * @return 该日持仓快照；无数据时返回空列表，并视情况附带能力提示
     * @throws BacktestValidationException 回测标识或认证主体缺失
     * @throws BacktestNotFoundException 回测不存在或不属于该主体
     */
    @Transactional(readOnly = true)
    public BacktestPositionSnapshot get(String runId, String ownerId, LocalDate date) {
        if (runId == null || runId.isBlank() || ownerId == null || ownerId.isBlank()) {
            throw new BacktestValidationException("回测标识或认证主体缺失");
        }
        runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        return positions.findSnapshot(runId, ownerId, date)
                .orElseGet(() -> new BacktestPositionSnapshot(
                        date,
                        java.util.List.of(),
                        date != null && positions.hasSnapshots(runId) ? null : NO_POSITION_OUTPUT));
    }
}
