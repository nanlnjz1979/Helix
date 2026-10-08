package com.helix.quant.simulator;

import java.time.LocalDate;

/**
 * 单日推进请求。
 *
 * @param tradeDate 目标交易日；为空时由服务端按会话 asofDate 推导下一交易日
 */
public record CreateSimulatorAdvanceRequest(LocalDate tradeDate) {
}
