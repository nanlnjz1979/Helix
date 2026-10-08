package com.helix.quant.simulator;

import java.util.List;

/** 账户摘要列表响应体。 */
public record SimulatorAccountList(List<SimulatorAccountSummary> items) {
}
