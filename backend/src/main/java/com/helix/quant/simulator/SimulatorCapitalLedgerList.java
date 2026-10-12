package com.helix.quant.simulator;

import java.util.List;

/**
 * 资金流水列表响应体（对账用）。
 *
 * @param items 流水条目，按时间倒序
 */
public record SimulatorCapitalLedgerList(List<SimulatorCapitalLedgerEntry> items) {
}
