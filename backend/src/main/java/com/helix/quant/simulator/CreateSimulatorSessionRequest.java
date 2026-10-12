package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 创建模拟会话请求。
 *
 * @param sourceBacktestRunId 来源回测运行 ID，必须为当前用户所有且状态为 SUCCEEDED
 * @param startDate 模拟起始交易日；为空时默认取回测结束后的下一交易日
 * @param agreementVersion 模拟交易协议版本，必须等于 {@code SimulatorSessionService.AGREEMENT_VERSION}
 * @param initialCapital 启动资金，从当前用户资金账户余额中划拨；为空时回退到回测快照的初始资金
 */
public record CreateSimulatorSessionRequest(
        String sourceBacktestRunId,
        LocalDate startDate,
        String agreementVersion,
        BigDecimal initialCapital) {
}
