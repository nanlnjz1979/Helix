package com.helix.quant.simulator;

import java.util.List;

/**
 * 同步 catch-up（一次性补齐多日）的执行结果。
 *
 * @param requestedDays 本次请求尝试推进的交易日数上限
 * @param completedDays 实际完成的交易日数
 * @param stopReason 停止原因：COMPLETED / MAX_DAYS_REACHED / CAUGHT_UP / NO_NEXT_TRADE_DATE /
 *                   SESSION_xxx（会话已非 RUNNING）/ 推进失败的错误码
 */
public record SimulatorCatchUpResponse(
        String sessionId,
        int requestedDays,
        int completedDays,
        String stopReason,
        List<SimulatorAdvanceResponse> advances) {
}
