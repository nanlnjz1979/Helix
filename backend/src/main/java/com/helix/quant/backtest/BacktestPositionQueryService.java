package com.helix.quant.backtest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * 回测持仓查询服务。
 *
 * <p>两种视图：按日期查某一天的持仓快照（无该日数据时返回空快照，并根据该运行是否已有任何快照
 * 决定是否提示「未启用持仓输出」）；按标的查该股逐日持仓序列（结果页叠加个股价格线用）。</p>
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
                        List.of(),
                        date != null && positions.hasSnapshots(runId) ? null : NO_POSITION_OUTPUT));
    }

    /**
     * 查询单个标的的逐日持仓序列（结果页用来在净值图上叠加个股价格线）。
     *
     * <p>空序列不是错误：没有持仓落库的部署、或该股在本次回测里从未持有，都会返回空列表，
     * 由前端决定「这只票没有可叠加的数据」怎么展示。</p>
     *
     * @param symbol 股票代码，必填；长度上限与成交查询保持一致（64）
     * @throws BacktestValidationException 标识缺失或 symbol 缺失/过长
     * @throws BacktestNotFoundException 回测不存在或不属于该主体
     */
    @Transactional(readOnly = true)
    public BacktestSymbolPositionSeries getSymbolSeries(String runId, String ownerId, String symbol) {
        if (runId == null || runId.isBlank() || ownerId == null || ownerId.isBlank()) {
            throw new BacktestValidationException("回测标识或认证主体缺失");
        }
        if (symbol == null || symbol.isBlank()) {
            throw new BacktestValidationException("symbol 不能为空");
        }
        if (symbol.length() > 64) {
            throw new BacktestValidationException("symbol 过长");
        }
        runs.findByIdForOwner(runId, ownerId)
                .orElseThrow(() -> new BacktestNotFoundException(runId));
        List<BacktestSymbolPosition> items = positions.findBySymbol(runId, ownerId, symbol);
        if (items.isEmpty()) return new BacktestSymbolPositionSeries(symbol, null, null, List.of());
        return new BacktestSymbolPositionSeries(symbol, items.get(0).date(), items.get(items.size() - 1).date(), items);
    }
}
