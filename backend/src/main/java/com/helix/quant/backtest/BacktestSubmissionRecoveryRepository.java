package com.helix.quant.backtest;

import java.util.List;

public interface BacktestSubmissionRecoveryRepository {
    List<String> findEligibleRunIds(int limit);
}
