package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BacktestLogQueryService {
    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 200;

    private final BacktestRunRepository runs;
    private final BacktestLogRepository logs;

    public BacktestLogQueryService(BacktestRunRepository runs, BacktestLogRepository logs) {
        this.runs = runs;
        this.logs = logs;
    }

    @Transactional(readOnly = true)
    public BacktestLogPage list(String runId, String ownerId, String cursor, Integer limit) {
        if (ownerId == null || ownerId.isBlank()) throw new BacktestValidationException("认证主体缺失");
        validateCursor(cursor);
        int pageLimit = limit == null ? DEFAULT_LIMIT : limit;
        if (pageLimit < 1 || pageLimit > MAX_LIMIT) {
            throw new BacktestValidationException("limit 必须在 1 到 200 之间");
        }
        runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        return logs.findPage(runId, cursor, pageLimit);
    }

    private void validateCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) return;
        try {
            if (Long.parseLong(cursor) < 0) throw new NumberFormatException();
        } catch (NumberFormatException exception) {
            throw new BacktestValidationException("cursor 不合法");
        }
    }
}
