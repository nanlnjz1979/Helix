package com.helix.quant.simulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Execution Gateway 回调回传的单日推进结果（SimAdvanceResult，schemaVersion 1.0）。
 *
 * <p>{@code expectedPortfolioStateVersion} 用于乐观锁校验：必须等于会话当前组合版本，
 * 否则拒绝落库并抛状态冲突。{@code status} 为 {@code succeeded} 时 {@code portfolioState} 必填。</p>
 */
public record SimulatorAdvanceResult(
        String schemaVersion,
        String advanceId,
        String sessionId,
        LocalDate tradeDate,
        String status,
        String errorCode,
        // 乐观锁期望版本，服务端据此校验并自增
        long expectedPortfolioStateVersion,
        List<Map<String, Object>> dayTrades,
        // 推进后的组合状态快照（现金、持仓等）
        Map<String, Object> portfolioState,
        List<Map<String, Object>> warnings,
        OffsetDateTime generatedAt,
        String celeryTaskId,
        List<Map<String, Object>> positionSnapshots) {
}
