package com.helix.quant.simulator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/**
 * 把交易日历 HTTP 响应转成固定快照的查询门面。
 *
 * <p>首次按所需区间取数并固定 {@code snapshotId}，后续分块查询都携带同一 ID；响应中的快照
 * 不一致即失败，避免一次业务操作里混入不同快照。所有日期语义方法见
 * {@link TradingCalendarOperation}。</p>
 */
@Service
public class TradingCalendarService {
    private static final int MAX_SPAN_DAYS = 366;
    private final TradingCalendarClient client;
    private final String market;

    @Autowired
    public TradingCalendarService(TradingCalendarClient client) {
        this(client, "CN_A");
    }

    public TradingCalendarService(TradingCalendarClient client, String market) {
        this.client = client;
        this.market = market;
    }

    /**
     * 在 [start, end] 区间内固定一个快照 ID，返回带该快照的惰性查询门面。
     *
     * <p>首次只请求 {@code start} 单日：它的唯一作用是拿到 {@code snapshotId}，逐日状态由
     * {@link TradingCalendarOperation} 按需查询。若这里按 [start, end] 整段取数，当 end 越过
     * 已发布快照的 coverageEnd 时，stockdata 会按契约返回 422 且不返回部分数据，结果日历明明
     * 可用却建不出会话、推不动（典型场景：回测结束于 2026-10-01，365 天窗口探到 2027 年）。</p>
     */
    public TradingCalendarOperation open(LocalDate start, LocalDate end, String snapshotId) {
        if (end.toEpochDay() - start.toEpochDay() > MAX_SPAN_DAYS - 1) {
            throw new SimulatorTradingCalendarException("交易日历查询区间超过 366 天");
        }
        String fixedSnapshot = client.fetch(market, start, start, snapshotId).snapshotId();
        return new TradingCalendarOperation(client, market, fixedSnapshot, MAX_SPAN_DAYS);
    }

    /** 不预先固定快照，调用方从首次查询结果拿到 snapshotId 后再继续。 */
    public TradingCalendarOperation open(LocalDate start, LocalDate end) {
        return open(start, end, null);
    }

    /** 为 [start, end] 返回状态序列（按日期升序），用于 catch-up 计划等。 */
    public List<TradingCalendarClient.TradingDay> days(LocalDate start, LocalDate end, String snapshotId) {
        return open(start, end, snapshotId).days(start, end);
    }
}
