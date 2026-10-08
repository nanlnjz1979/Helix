package com.helix.quant.backtest;

import java.util.List;

/**
 * 历史提交失败恢复的数据端口：列出可兜底清理的 runId（提交事件已失败但仍卡在非终态的僵尸运行）。
 */
public interface BacktestSubmissionRecoveryRepository {
    List<String> findEligibleRunIds(int limit);
}
