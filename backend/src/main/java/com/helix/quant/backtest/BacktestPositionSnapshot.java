package com.helix.quant.backtest;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDate;
import java.util.List;

/** 某日持仓快照：日期 + 持仓列表 + 能力提示（如未启用持仓输出）。 */
public record BacktestPositionSnapshot(
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        LocalDate date,
        List<BacktestPosition> items,
        String capabilityMessage) {
    public BacktestPositionSnapshot {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
