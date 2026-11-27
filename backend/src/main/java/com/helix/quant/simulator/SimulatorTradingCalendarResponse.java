package com.helix.quant.simulator;

import java.time.LocalDate;
import java.util.List;

/**
 * 模拟会话的交易日历视图：给前端渲染「交易日时间轴」用。
 *
 * <p>时间轴要区分「已推进 / 待发布 / 未到」三种交易日状态，前端不能自己按工作日推算
 * （周末与法定节假日会算错）。本响应按真实交易日历逐日给出状态，前端直接映射到球色。</p>
 *
 * <p>{@code state} 取值：
 * <ul>
 *   <li>{@code advanced} 已推进：会话已推进到该交易日，且有完整净值点</li>
 *   <li>{@code traded} 已推进但当日无成交：同样属于已推进，只是当日没有撮合</li>
 *   <li>{@code pending} 待发布：交易日已确认，但行情数据尚未就绪，不能推进</li>
 *   <li>{@code future} 未到：交易日已确认，行情已就绪，但会话还没推进到</li>
 *   <li>{@code closed} 非交易日（周末/休市），不属于交易日轴</li>
 * </ul>
 * 当日成交笔数（buyCount/sellCount）来自真实成交流水，前端据此决定球色与买卖方向。
 */
public record SimulatorTradingCalendarResponse(
        String sessionId,
        LocalDate from,
        LocalDate to,
        // 数据集最新就绪版本的完整交易日；前端用它标出「待发布区间」的起点。
        LocalDate latestCompleteTradingDate,
        // 会话下一可推进交易日；日历不可用时为 null。
        LocalDate nextTradeDate,
        // 与会话响应同口径的状态枚举：READY / WAITING_FOR_DATA / CAUGHT_UP 等。
        String nextTradeDateStatus,
        List<TradingDay> days) {

    /**
     * 单个自然日在时间轴上的状态。
     *
     * @param date 自然日
     * @param state {@code advanced} / {@code pending} / {@code future} / {@code closed}
     * @param tradeDate 真实交易日；非交易日为 null
     * @param buyCount 当日买入成交笔数
     * @param sellCount 当日卖出成交笔数
     * @param tradeCount 当日成交总笔数
     * @param equityTotalValue 当日收盘总权益；未推进或估值不完整为 null
     * @param dailyReturn 当日收益率（小数比率）；未推进或首日无基准为 null
     */
    public record TradingDay(
            LocalDate date,
            String state,
            LocalDate tradeDate,
            int buyCount,
            int sellCount,
            int tradeCount,
            java.math.BigDecimal equityTotalValue,
            java.math.BigDecimal dailyReturn) {
    }
}
