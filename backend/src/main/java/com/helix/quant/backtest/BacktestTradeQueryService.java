package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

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
