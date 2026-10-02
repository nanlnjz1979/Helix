package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

@Service
public class BacktestPositionQueryService {
    private static final String NO_POSITION_OUTPUT = "当前回测未启用持仓输出";

    private final BacktestRunRepository runs;
    private final BacktestPositionRepository positions;

    public BacktestPositionQueryService(BacktestRunRepository runs, BacktestPositionRepository positions) {
        this.runs = runs;
        this.positions = positions;
    }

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
