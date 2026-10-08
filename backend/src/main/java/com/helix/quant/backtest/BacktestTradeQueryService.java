package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * 回测成交明细查询服务：先按 run 归属校验，再分页返回成交，支持 symbol/side/date 过滤。
 * 分页大小上限 100，side 仅接受 buy/sell。
 */
@Service
public class BacktestTradeQueryService {
    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 100;

    private final BacktestRunRepository runs;
    private final BacktestTradeRepository trades;

    public BacktestTradeQueryService(BacktestRunRepository runs, BacktestTradeRepository trades) {
        this.runs = runs;
        this.trades = trades;
    }

    /**
     * 分页查询某次回测的成交明细。
     *
     * @param runId    回测运行 ID
     * @param ownerId  请求方用户 ID，须为运行归属人，否则抛 BacktestNotFoundException
     * @param cursor   游标（上一页最后一条的编码），可为空
     * @param pageSize 每页大小，为空取默认 50，范围 1..100
     * @param symbol   股票代码过滤，可空
     * @param side     方向过滤（buy/sell），可空
     * @param date     交易日过滤（按东八区自然日），可空
     */
    @Transactional(readOnly = true)
    public BacktestTradePage list(String runId, String ownerId, String cursor, Integer pageSize,
                                  String symbol, String side, LocalDate date) {
        if (runId == null || runId.isBlank() || ownerId == null || ownerId.isBlank()) {
            throw new BacktestValidationException("回测标识或认证主体缺失");
        }
        int resolvedPageSize = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        if (resolvedPageSize < 1 || resolvedPageSize > MAX_PAGE_SIZE) {
            throw new BacktestValidationException("pageSize 必须在 1 到 100 之间");
        }
        if (symbol != null && symbol.length() > 64) {
            throw new BacktestValidationException("symbol 过长");
        }
        if (side != null && !side.isBlank() && !side.equals("buy") && !side.equals("sell")) {
            throw new BacktestValidationException("side 仅支持 buy 或 sell");
        }
        runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        return trades.findPage(runId, ownerId, cursor, resolvedPageSize, blankToNull(symbol), blankToNull(side), date);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
