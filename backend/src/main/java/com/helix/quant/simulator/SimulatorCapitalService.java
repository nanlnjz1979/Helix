package com.helix.quant.simulator;

import com.helix.quant.system.Ids;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 模拟盘资金账户服务：虚拟资金池的划拨与结算。
 *
 * <p>每个用户一个账户，初始 {@link #INITIAL_CAPITAL}（1000 万）。新建模拟会话时从余额划出
 * 启动资金；会话停止时按当前总市值结算归还。所有变动记流水，便于对账。</p>
 *
 * <p>划拨/结算在事务内先对账户行加锁（{@code SELECT ... FOR UPDATE}），串行化同一用户的并发操作，
 * 避免超额划拨。</p>
 */
@Service
public class SimulatorCapitalService {
    /** 每个用户的初始虚拟资金：1000 万。 */
    public static final BigDecimal INITIAL_CAPITAL = new BigDecimal("10000000");

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final int RATE_SCALE = 8;
    /** 单用户会话扫描上限；summary/equityCurve/回填共用，保证回填范围不小于统计范围。 */
    private static final int SESSION_SCAN_LIMIT = 200;

    private final SimulatorCapitalAccountRepository accounts;
    private final SimulatorSessionRepository sessions;
    private final SimulatorLedgerRepository ledger;

    public SimulatorCapitalService(SimulatorCapitalAccountRepository accounts, SimulatorSessionRepository sessions) {
        this(accounts, sessions, null);
    }

    @Autowired
    public SimulatorCapitalService(SimulatorCapitalAccountRepository accounts, SimulatorSessionRepository sessions,
                                   SimulatorLedgerRepository ledger) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.ledger = ledger;
    }

    /** 读取账户；不存在时按初始资金初始化（幂等）。 */
    @Transactional
    public SimulatorCapitalAccount ensureAccount(String userId) {
        return accounts.findByUser(userId).orElseGet(() -> {
            accounts.insertIfAbsent(initial(userId));
            return accounts.findByUser(userId)
                    .orElseThrow(() -> new IllegalStateException("资金账户初始化失败: " + userId));
        });
    }

    /** 读取并锁定账户（须在事务内调用，用于划拨/结算）；不存在时先初始化再锁。 */
    private SimulatorCapitalAccount ensureAccountForUpdate(String userId) {
        return accounts.findByUserForUpdate(userId).orElseGet(() -> {
            accounts.insertIfAbsent(initial(userId));
            return accounts.findByUserForUpdate(userId)
                    .orElseThrow(() -> new IllegalStateException("资金账户初始化失败: " + userId));
        });
    }

    private static SimulatorCapitalAccount initial(String userId) {
        return new SimulatorCapitalAccount(userId, INITIAL_CAPITAL, INITIAL_CAPITAL, ZERO, null, null);
    }

    /** 当前可用余额（未划拨）。 */
    public BigDecimal availableBalance(String userId) {
        return ensureAccount(userId).cashBalance();
    }

    /**
     * 从余额划拨启动资金给一个模拟会话。
     *
     * @throws SimulatorValidationException 金额非正，或可用余额不足
     */
    @Transactional
    public void allocate(String userId, String sessionId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new SimulatorValidationException("启动资金必须大于 0");
        }
        SimulatorCapitalAccount account = ensureAccountForUpdate(userId);
        if (account.cashBalance().compareTo(amount) < 0) {
            throw new SimulatorValidationException(
                    "可用资金不足：可用 " + account.cashBalance().stripTrailingZeros().toPlainString()
                            + "，本次需要 " + amount.stripTrailingZeros().toPlainString());
        }
        BigDecimal after = account.cashBalance().subtract(amount);
        accounts.updateBalances(userId, after, account.realizedPnl());
        accounts.appendLedger(ledgerEntry(userId, sessionId, "ALLOCATE", amount, after, "划拨启动资金"));
    }

    /**
     * 会话停止时结算：把当前总市值归还余额，并把盈亏计入已实现。
     *
     * @param allocated 该会话当初划拨的启动资金，用于计算已实现盈亏
     * @param settleValue 结算当刻的总市值（现金 + 持仓市值）
     */
    @Transactional
    public void settle(String userId, String sessionId, BigDecimal allocated, BigDecimal settleValue) {
        BigDecimal value = settleValue == null ? ZERO : settleValue;
        BigDecimal base = allocated == null ? ZERO : allocated;
        SimulatorCapitalAccount account = ensureAccountForUpdate(userId);
        BigDecimal after = account.cashBalance().add(value);
        BigDecimal realized = account.realizedPnl().add(value.subtract(base));
        accounts.updateBalances(userId, after, realized);
        accounts.appendLedger(ledgerEntry(userId, sessionId, "SETTLE", value, after, "停止结算归还"));
    }

    /**
     * 会话停止时结算：取该会话最新总市值归还余额（尚未推进过时回退到启动资金）。
     *
     * @return 实际结算归还的金额
     */
    @Transactional
    public BigDecimal settleFromLatest(String userId, String sessionId, BigDecimal allocated) {
        BigDecimal latest = latestTotalValue(sessionId);
        BigDecimal settleValue = latest != null ? latest : (allocated == null ? ZERO : allocated);
        settle(userId, sessionId, allocated, settleValue);
        return settleValue;
    }

    /** 账户总览：聚合未停止会话的最新市值，给出总资产与总收益。 */
    @Transactional
    public SimulatorCapitalSummary summary(String userId) {
        SimulatorCapitalAccount account = ensureAccount(userId);
        List<SimulatorSessionRecord> records = sessions.listByOwner(userId, SESSION_SCAN_LIMIT);

        BigDecimal allocated = ZERO;
        BigDecimal activeValue = ZERO;
        Map<String, BigDecimal> settleValues = accounts.latestSettleValues(userId);
        List<SimulatorCapitalSummary.SessionPosition> positions = new ArrayList<>();
        for (SimulatorSessionRecord session : records) {
            BigDecimal base = session.initialCapital() == null ? ZERO : session.initialCapital();
            BigDecimal current;
            boolean valuationComplete = true;
            if ("STOPPED".equals(session.status())) {
                // 已停止：用最近一次结算归还额（缺失时回退到启动资金）
                BigDecimal settled = settleValues.get(session.id());
                current = settled != null ? settled : base;
            } else {
                allocated = allocated.add(base);
                BigDecimal latest = latestTotalValue(session.id());
                if (latest != null) {
                    current = latest;
                } else {
                    // 尚未推进过：按启动资金计入，但标记估值未完成
                    current = base;
                    valuationComplete = false;
                }
                activeValue = activeValue.add(current);
            }
            positions.add(new SimulatorCapitalSummary.SessionPosition(
                    session.id(), session.status(), base, current, current.subtract(base), valuationComplete));
        }

        BigDecimal totalAssets = account.cashBalance().add(activeValue);
        BigDecimal totalPnl = totalAssets.subtract(account.initialCapital());
        BigDecimal returnRate = account.initialCapital().signum() > 0
                ? totalPnl.divide(account.initialCapital(), RATE_SCALE, RoundingMode.HALF_UP)
                : ZERO;
        return new SimulatorCapitalSummary(
                account.initialCapital(), account.cashBalance(), allocated, activeValue,
                account.realizedPnl(), activeValue.subtract(allocated),
                totalAssets, totalPnl, returnRate, List.copyOf(positions));
    }

    /** 资金流水（对账用）：最近 {@code limit} 条划拨/结算记录，按时间倒序，上限 200 条。 */
    @Transactional
    public List<SimulatorCapitalLedgerEntry> ledger(String userId, int limit) {
        ensureAccount(userId);
        int capped = Math.max(1, Math.min(limit, 200));
        return accounts.listLedger(userId, capped);
    }

    /**
     * 回填历史会话缺失的资金流水。
     *
     * <p>资金账户功能上线前创建的会话没有划拨记录，于是余额没被扣过、流水也对不上：可用余额虚高、
     * 总收益虚增，删除或停止这类会话还会把从没扣过的钱加回余额。本方法按会话创建时间顺序补记
     * {@code ALLOCATE}，为已停止且缺 {@code SETTLE} 的会话补记结算（结算值取该会话最新净值，
     * 没有净值就回退到启动资金），并把余额与已实现盈亏一次同步到自洽状态。</p>
     *
     * <p>幂等：已经存在对应流水的会话不会重复补记，可反复执行。{@code dryRun=true} 时只计算不落库。</p>
     */
    @Transactional
    public SimulatorCapitalBackfillResult backfillLedger(String userId, boolean dryRun) {
        SimulatorCapitalAccount account = ensureAccount(userId);
        Map<String, Set<String>> recorded = accounts.ledgerEntryTypesBySession(userId);
        // 按创建时间升序，让补记流水的 cash_balance_after 呈现为一条单调的时间序列
        List<SimulatorSessionRecord> records = sessions.listByOwner(userId, SESSION_SCAN_LIMIT).stream()
                .sorted(Comparator.comparing(SimulatorSessionRecord::createdAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();

        BigDecimal cash = account.cashBalance();
        BigDecimal realized = account.realizedPnl();
        BigDecimal allocatedTotal = ZERO;
        BigDecimal settledTotal = ZERO;
        int allocatedCount = 0;
        int settledCount = 0;
        List<SimulatorCapitalBackfillResult.Entry> entries = new ArrayList<>();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        for (SimulatorSessionRecord session : records) {
            Set<String> types = recorded.getOrDefault(session.id(), Set.of());
            BigDecimal base = session.initialCapital() == null ? ZERO : session.initialCapital();
            if (!types.contains("ALLOCATE")) {
                cash = cash.subtract(base);
                allocatedTotal = allocatedTotal.add(base);
                allocatedCount += 1;
                entries.add(new SimulatorCapitalBackfillResult.Entry(session.id(), "ALLOCATE", base, cash));
                if (!dryRun) {
                    accounts.appendLedger(new SimulatorCapitalLedgerEntry(Ids.generate("cap_"), userId,
                            session.id(), "ALLOCATE", base, cash, "历史会话划拨回填", now));
                }
            }
            if ("STOPPED".equals(session.status()) && !types.contains("SETTLE")) {
                BigDecimal latest = latestTotalValue(session.id());
                BigDecimal settleValue = latest != null ? latest : base;
                cash = cash.add(settleValue);
                realized = realized.add(settleValue.subtract(base));
                settledTotal = settledTotal.add(settleValue);
                settledCount += 1;
                entries.add(new SimulatorCapitalBackfillResult.Entry(session.id(), "SETTLE", settleValue, cash));
                if (!dryRun) {
                    accounts.appendLedger(new SimulatorCapitalLedgerEntry(Ids.generate("cap_"), userId,
                            session.id(), "SETTLE", settleValue, cash, "历史会话结算回填", now));
                }
            }
        }

        if (!dryRun && !entries.isEmpty()) {
            accounts.updateBalances(userId, cash, realized);
        }
        return new SimulatorCapitalBackfillResult(dryRun, allocatedCount, settledCount, allocatedTotal,
                settledTotal, account.cashBalance(), cash, account.realizedPnl(), realized, List.copyOf(entries));
    }

    /**
     * 账户级总资产走势：用资金流水还原现金，用各会话净值曲线汇总未结算市值，按事件日合成。
     *
     * <p>{@code days} 钳制到 7–365；窗口末日与 {@link #summary(String)} 对齐，保证卡片数字一致。</p>
     */
    @Transactional
    public SimulatorCapitalEquityCurve equityCurve(String userId, int days) {
        int cappedDays = Math.max(7, Math.min(days, 365));
        SimulatorCapitalAccount account = ensureAccount(userId);
        LocalDate end = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        LocalDate start = end.minusDays(cappedDays - 1L);

        List<SimulatorCapitalLedgerEntry> newestFirst = accounts.listLedger(userId, 500);
        List<SimulatorCapitalLedgerEntry> ledgerAsc = new ArrayList<>(newestFirst);
        Collections.reverse(ledgerAsc);

        List<SimulatorSessionRecord> sessionRecords = sessions.listByOwner(userId, SESSION_SCAN_LIMIT);
        Map<String, NavigableMap<LocalDate, BigDecimal>> sessionCurves = new HashMap<>();
        TreeSet<LocalDate> dates = new TreeSet<>();
        dates.add(start);
        dates.add(end);

        for (SimulatorCapitalLedgerEntry entry : ledgerAsc) {
            LocalDate day = entry.createdAt().atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDate();
            if (!day.isBefore(start) && !day.isAfter(end)) {
                dates.add(day);
            }
        }

        for (SimulatorSessionRecord session : sessionRecords) {
            if (session.startDate() != null && !session.startDate().isBefore(start) && !session.startDate().isAfter(end)) {
                dates.add(session.startDate());
            }
            NavigableMap<LocalDate, BigDecimal> curve = new TreeMap<>();
            if (ledger != null) {
                for (Map<String, Object> point : ledger.listEquityCurve(session.id())) {
                    Object rawDate = point.get("tradeDate");
                    Object rawValue = point.get("totalValue");
                    if (rawDate == null || rawValue == null) {
                        continue;
                    }
                    LocalDate tradeDate = LocalDate.parse(String.valueOf(rawDate));
                    BigDecimal totalValue = rawValue instanceof BigDecimal decimal
                            ? decimal : new BigDecimal(String.valueOf(rawValue));
                    if (!tradeDate.isAfter(end)) {
                        curve.put(tradeDate, totalValue);
                        if (!tradeDate.isBefore(start)) {
                            dates.add(tradeDate);
                        }
                    }
                }
            }
            sessionCurves.put(session.id(), curve);
        }

        List<SimulatorCapitalEquityCurve.Point> points = new ArrayList<>();
        for (LocalDate day : dates) {
            if (day.isBefore(start) || day.isAfter(end) || day.equals(end)) {
                continue;
            }
            BigDecimal cash = cashAsOf(account.initialCapital(), ledgerAsc, day);
            BigDecimal active = activeValueAsOf(sessionRecords, sessionCurves, ledgerAsc, day);
            points.add(new SimulatorCapitalEquityCurve.Point(
                    day.toString(), cash.add(active), cash, active));
        }

        SimulatorCapitalSummary live = summary(userId);
        points.add(new SimulatorCapitalEquityCurve.Point(
                end.toString(), live.totalAssets(), live.cashBalance(), live.activeValue()));

        if (points.size() == 1) {
            points.add(0, new SimulatorCapitalEquityCurve.Point(
                    start.toString(), account.initialCapital(), account.initialCapital(), ZERO));
        }

        return new SimulatorCapitalEquityCurve(cappedDays, account.initialCapital(), List.copyOf(points));
    }

    private static BigDecimal cashAsOf(BigDecimal initialCapital, List<SimulatorCapitalLedgerEntry> ledgerAsc,
                                       LocalDate day) {
        BigDecimal cash = initialCapital;
        for (SimulatorCapitalLedgerEntry entry : ledgerAsc) {
            LocalDate entryDay = entry.createdAt().atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDate();
            if (entryDay.isAfter(day)) {
                break;
            }
            cash = entry.cashBalanceAfter();
        }
        return cash;
    }

    private static BigDecimal activeValueAsOf(List<SimulatorSessionRecord> sessionRecords,
                                              Map<String, NavigableMap<LocalDate, BigDecimal>> sessionCurves,
                                              List<SimulatorCapitalLedgerEntry> ledgerAsc,
                                              LocalDate day) {
        BigDecimal active = ZERO;
        for (SimulatorSessionRecord session : sessionRecords) {
            if (!sessionActiveOn(session, ledgerAsc, day)) {
                continue;
            }
            NavigableMap<LocalDate, BigDecimal> curve = sessionCurves.get(session.id());
            BigDecimal value = null;
            if (curve != null) {
                Map.Entry<LocalDate, BigDecimal> floor = curve.floorEntry(day);
                if (floor != null) {
                    value = floor.getValue();
                }
            }
            if (value == null && session.initialCapital() != null) {
                value = session.initialCapital();
            }
            if (value != null) {
                active = active.add(value);
            }
        }
        return active;
    }

    /** 会话在 {@code day} 仍占用资金：已开始且当日及之前尚未结算。 */
    private static boolean sessionActiveOn(SimulatorSessionRecord session,
                                           List<SimulatorCapitalLedgerEntry> ledgerAsc,
                                           LocalDate day) {
        LocalDate startDate = session.startDate();
        if (startDate == null) {
            startDate = session.createdAt().atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDate();
        }
        if (startDate.isAfter(day)) {
            return false;
        }
        for (SimulatorCapitalLedgerEntry entry : ledgerAsc) {
            if (!"SETTLE".equals(entry.entryType()) || !session.id().equals(entry.sessionId())) {
                continue;
            }
            LocalDate settleDay = entry.createdAt().atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDate();
            if (!settleDay.isAfter(day)) {
                return false;
            }
        }
        return true;
    }

    /** 会话最新净值总市值；无账本或尚未推进时返回 null。 */
    private BigDecimal latestTotalValue(String sessionId) {
        if (ledger == null) {
            return null;
        }
        return ledger.findLatestEquityTotalValue(sessionId).orElse(null);
    }

    private static SimulatorCapitalLedgerEntry ledgerEntry(String userId, String sessionId, String type,
                                                           BigDecimal amount, BigDecimal after, String note) {
        return new SimulatorCapitalLedgerEntry(
                Ids.generate("cap_"), userId, sessionId, type, amount, after, note,
                OffsetDateTime.now(ZoneOffset.UTC));
    }
}
