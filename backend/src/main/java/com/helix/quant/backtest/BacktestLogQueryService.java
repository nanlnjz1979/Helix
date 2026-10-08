package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 回测日志查询服务。
 *
 * <p>游标分页，单页大小缺省 50、上限 200。</p>
 */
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

    /**
     * 分页查询指定回测的日志。
     *
     * @param cursor 游标（非负整数字符串），空表示从头
     * @param limit  单页大小，缺省 50，须在 1..200
     * @throws BacktestValidationException 认证主体缺失、游标非法或 limit 越界
     * @throws BacktestNotFoundException 回测不存在或不属于该主体
     */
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
