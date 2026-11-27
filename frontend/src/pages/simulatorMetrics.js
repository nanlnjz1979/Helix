/**
 * 模拟会话的绩效指标计算。
 *
 * <p>单独成文件是为了打断循环依赖：SimulatorSessions.js 要用这些函数，
 * SimulatorComparison.js 也要用，若后者从前者 import 就形成环，
 * 模块初始化顺序会让函数在运行时是 undefined。</p>
 */

/**
 * 年化所需的最少交易日数。
 *
 * <p>不足一年时把区间收益外推成年化是统计上没有意义的：56 天的年化夏普的
 * bootstrap 95% 置信区间可以跨过 0，区分不出「策略有效」与「策略无效」。
 * 因此未满门槛时只给区间指标，年化类指标一律不显示数值。</p>
 */
export const ANNUALIZATION_MIN_DAYS = 252;

/**
 * 计算一段净值的区间指标。
 *
 * <p>只算不依赖年化外推的指标：累计收益、波动、回撤、胜率、最好/最差单日。
 * 年化类指标单独处理（见 {@link resolveAnnualizedMetrics}），因为它们有样本门槛。</p>
 *
 * @param {Array<{date?: string, value: number, return?: number|null}>} points 净值点
 * @returns {object|null} 指标集合；样本不足两个点时返回 null
 */
export function computeIntervalMetrics(points) {
  const rows = (points || []).filter((point) => Number.isFinite(Number(point?.value)));
  if (rows.length < 2) return null;

  const values = rows.map((point) => Number(point.value));
  const returns = rows
    .map((point) => point.return)
    .filter((value) => value != null && Number.isFinite(Number(value)))
    .map(Number);

  const totalReturn = values[values.length - 1] / values[0] - 1;

  let peak = values[0];
  let maxDrawdown = 0;
  for (const value of values) {
    if (value > peak) peak = value;
    const drawdown = value / peak - 1;
    if (drawdown < maxDrawdown) maxDrawdown = drawdown;
  }

  const mean = returns.length ? returns.reduce((sum, value) => sum + value, 0) / returns.length : 0;
  const variance = returns.length
    ? returns.reduce((sum, value) => sum + (value - mean) ** 2, 0) / returns.length
    : 0;
  const dailyStd = Math.sqrt(variance);

  return {
    days: rows.length,
    totalReturn,
    maxDrawdown,
    // 年化波动：日波动 × √252，不需要样本门槛（60 天以上就可用）
    annualizedVolatility: dailyStd * Math.sqrt(ANNUALIZATION_MIN_DAYS),
    winRate: returns.length ? returns.filter((value) => value > 0).length / returns.length : null,
    bestDay: returns.length ? Math.max(...returns) : null,
    worstDay: returns.length ? Math.min(...returns) : null
  };
}

/**
 * 计算年化类指标，但只在样本足够时给出数值。
 *
 * @param {Array<{value: number, return?: number|null}>} points 净值点
 * @param {number} minDays 样本门槛（默认 252 个交易日）
 * @returns {{available: boolean, days: number, remaining: number, annualizedReturn?: number, sharpe?: number, calmar?: number}}
 */
export function resolveAnnualizedMetrics(points, minDays = ANNUALIZATION_MIN_DAYS) {
  const rows = (points || []).filter((point) => Number.isFinite(Number(point?.value)));
  const days = rows.length;
  const base = { days, remaining: Math.max(0, minDays - days), available: days >= minDays };
  if (!base.available || days < 2) return base;

  const values = rows.map((point) => Number(point.value));
  const returns = rows
    .map((point) => point.return)
    .filter((value) => value != null && Number.isFinite(Number(value)))
    .map(Number);
  if (!returns.length) return base;

  const start = values[0];
  const end = values[values.length - 1];
  if (start <= 0 || end <= 0) return base;

  const years = days / ANNUALIZATION_MIN_DAYS;
  const annualizedReturn = (end / start) ** (1 / years) - 1;
  const mean = returns.reduce((sum, value) => sum + value, 0) / returns.length;
  const dailyStd = Math.sqrt(
    returns.reduce((sum, value) => sum + (value - mean) ** 2, 0) / returns.length
  );
  const annualizedVolatility = dailyStd * Math.sqrt(ANNUALIZATION_MIN_DAYS);

  let peak = values[0];
  let maxDrawdown = 0;
  for (const value of values) {
    if (value > peak) peak = value;
    const drawdown = value / peak - 1;
    if (drawdown < maxDrawdown) maxDrawdown = drawdown;
  }

  return {
    ...base,
    annualizedReturn,
    annualizedVolatility,
    sharpe: annualizedVolatility > 0 ? annualizedReturn / annualizedVolatility : null,
    calmar: maxDrawdown < 0 ? annualizedReturn / Math.abs(maxDrawdown) : null
  };
}

/**
 * 把基准日收益序列换算成区间基准收益。
 *
 * <p>基准收益按日复利累乘，与策略净值同一口径；缺任何一天都不补齐，
 * 因为缺日的基准收益算出来的基准区间收益是不可信的。</p>
 *
 * @param {Array<{date?: string, benchmarkReturn?: number|null}>} points
 * @returns {number|null} 基准区间收益；无有效数据时返回 null
 */
export function computeBenchmarkReturn(points) {
  const returns = (points || [])
    .map((point) => point?.benchmarkReturn)
    .filter((value) => value != null && Number.isFinite(Number(value)))
    .map(Number);
  if (!returns.length) return null;
  return returns.reduce((acc, value) => acc * (1 + value), 1) - 1;
}

/**
 * 计算超额收益：策略区间收益减去基准区间收益。
 *
 * @param {number|null} strategyReturn 策略区间收益
 * @param {number|null} benchmarkReturn 基准区间收益
 * @returns {number|null} 超额收益；缺基准时返回 null（不能当成 0）
 */
export function computeExcessReturn(strategyReturn, benchmarkReturn) {
  if (strategyReturn == null || benchmarkReturn == null) return null;
  return strategyReturn - benchmarkReturn;
}

/**
 * 比较同一推进记录的「新旧」：先比交易日，再比创建时间，最后按 id 兜底。
 *
 * <p>同日重试可能产生多条记录，createdAt 也可能缺失；只按数组位置或只按 id
 * 都会让页面在刷新后显示旧结果。这里用统一比较器保证结果卡、悬浮层与当日诊断
 * 看到同一条最终记录。</p>
 */
export function compareAdvanceAge(left, right) {
  const leftDate = String(left?.tradeDate || '');
  const rightDate = String(right?.tradeDate || '');
  if (leftDate !== rightDate) return leftDate.localeCompare(rightDate);

  const leftTime = Date.parse(left?.createdAt || '');
  const rightTime = Date.parse(right?.createdAt || '');
  const leftValid = Number.isFinite(leftTime);
  const rightValid = Number.isFinite(rightTime);
  if (leftValid !== rightValid) return leftValid ? 1 : -1;
  if (leftValid && leftTime !== rightTime) return leftTime - rightTime;

  return String(left?.id || '').localeCompare(String(right?.id || ''));
}

export function selectLatestAdvanceForDate(current, candidate) {
  if (!candidate || !candidate.tradeDate) return current || null;
  if (!current || current.tradeDate !== candidate.tradeDate) return candidate;
  return compareAdvanceAge(current, candidate) <= 0 ? candidate : current;
}

/**
 * 选择页面要展示的推进结果：实时推进优先，刷新后回退到已持久化的最新记录。
 */
export function resolveDisplayedAdvance(advance, advanceHistory) {
  if (advance) return advance;
  return (advanceHistory || []).reduce(
    (latest, row) => row?.tradeDate && compareAdvanceAge(latest, row) < 0 ? row : latest,
    null
  );
}

/**
 * 把回测和实盘各自的基准日收益折算到策略曲线同一金额轴上。
 *
 * <p>基准曲线按收益复利而不是画指数点位：沪深300 的 3000 点与账户的 300 万
 * 不是同一量纲，直接共用 Y 轴会把策略压成直线。每个区间都从该段策略首值起步，
 * 让基准与策略在起点重合，之后只比较累计收益路径。</p>
 */
export function buildBenchmarkEquity(
  backtestBenchmarkPoints,
  simulatorEquityPoints,
  initialCapital,
  backtestEndValue,
  backtestEndDate
) {
  const appendSegment = (rows, points, firstValue, readDate, readReturn, includeFirstReturn = false) => {
    let value = Number(firstValue);
    if (!Number.isFinite(value) || value <= 0) return rows;
    let index = 0;
    for (const point of points || []) {
      const date = readDate(point);
      if (!date) continue;
      const dailyReturn = Number(readReturn(point));
      // 回测首日可能自带当日收益；实盘段从接续点重新起算，首日收益不重复计入。
      if ((index > 0 || includeFirstReturn) && Number.isFinite(dailyReturn)) {
        value *= 1 + dailyReturn;
      }
      rows.push({ date: String(date), value: Math.round(value * 1e6) / 1e6 });
      index += 1;
    }
    return rows;
  };

  const backtestRows = (backtestBenchmarkPoints || [])
    .filter((point) => point?.date)
    .slice()
    .sort((left, right) => String(left.date).localeCompare(String(right.date)));
  const simulatorRows = (simulatorEquityPoints || [])
    .filter((point) => point?.tradeDate)
    .slice()
    .sort((left, right) => String(left.tradeDate).localeCompare(String(right.tradeDate)));
  const rows = appendSegment(
    [],
    backtestRows,
    initialCapital,
    (point) => point.date,
    (point) => point.dailyReturn
  );

  const boundaryDate = String(backtestEndDate || '');
  let simFirstValue = Number(backtestEndValue);
  if (boundaryDate && rows.length) {
    const boundaryIndex = rows.findIndex((point) => point.date === boundaryDate);
    if (boundaryIndex >= 0) simFirstValue = rows[boundaryIndex].value;
  }
  const backtestBenchmarkRows = rows.filter(
    (point) => !boundaryDate || point.date <= boundaryDate
  );
  const simulatorBenchmarkRows = appendSegment(
    [],
    simulatorRows,
    simFirstValue,
    (point) => point.tradeDate,
    (point) => point.benchmarkDailyReturn
  );
  return [...backtestBenchmarkRows, ...simulatorBenchmarkRows];
}

/**
 * 把基准点对齐到曲线日期轴，生成不抢主曲线注意力的虚线 series。
 */
export function buildBenchmarkSeries(dates, points, name, color) {
  const byDate = new Map(
    (points || [])
      .filter((point) => point?.date && Number.isFinite(Number(point.value)))
      .map((point) => [String(point.date), Number(point.value)])
  );
  if (!byDate.size) return null;
  return {
    name,
    type: 'line',
    smooth: false,
    showSymbol: false,
    lineStyle: { width: 1.5, type: 'dashed', color },
    itemStyle: { color },
    areaStyle: { opacity: 0 },
    data: (dates || []).map((date) => (
      byDate.has(date) ? [Date.parse(date), byDate.get(date)] : null
    ))
  };
}

export function mergeBacktestAndSimEquity(backtestPoints, simPoints, initialCapital) {
  const backtest = (backtestPoints || [])
    .filter((point) => point && point.date && Number.isFinite(Number(point.marketValue)))
    .map((point) => ({ date: String(point.date), totalValue: Number(point.marketValue) }));
  const sim = (simPoints || [])
    .filter((point) => point && point.tradeDate && Number.isFinite(Number(point.totalValue)))
    .map((point) => ({ date: String(point.tradeDate), totalValue: Number(point.totalValue) }));

  if (!backtest.length) {
    return { points: sim, backtestCount: 0, chained: false };
  }
  if (!sim.length) {
    return { points: backtest, backtestCount: backtest.length, chained: false };
  }

  const backtestLast = backtest[backtest.length - 1];
  const capital = Number(initialCapital);
  // 起始资金缺失或非正时不能换算，直接退回两段各自的原值，避免除出错误数字。
  const canChain = Number.isFinite(capital) && capital > 0;
  // 实盘首日必须晚于回测末日才谈得上「接上」；区间重叠或倒序时保持原值不硬接。
  const chained = canChain && sim[0].date > backtestLast.date;
  if (!chained) {
    return { points: [...backtest, ...sim], backtestCount: backtest.length, chained: false };
  }

  const merged = [...backtest];
  for (const point of sim) {
    const factor = point.totalValue / capital;
    merged.push({ date: point.date, totalValue: backtestLast.totalValue * factor });
  }
  return { points: merged, backtestCount: backtest.length, chained: true };
}

/**
 * 曲线上要绘制哪些线。
 *
 * <p>TradingView 的做法：所有线都是可开关的叠加层，默认只给主曲线。
 * 虚拟交易页默认同时画回测段、实盘段和基准三条线，用户没法自己决定看哪条，
 * 于是每条线都得看懂才能用。可开关后，图默认只画实盘，其余按需打开。</p>
 *
 * @param {{backtest?: boolean, benchmark?: boolean}} toggles 各线的开关状态
 * @returns {{backtest: boolean, benchmark: boolean}} 生效的开关状态
 */
export function resolveChartSeriesVisibility(toggles) {
  return {
    backtest: toggles?.backtest !== false,
    benchmark: toggles?.benchmark !== false
  };
}

/**
 * 历史收益的区间档位。
 *
 * <p>按**交易日**而不是自然日切分：策略只在交易日推进，自然日切片会把周末与
 * 法定节假日算进去，「近一月」到底几个交易日就成了糊涂账。</p>
 */
export const PERIOD_OPTIONS = [
  { key: 'day', label: '日', tradingDays: 1 },
  { key: 'week', label: '周', tradingDays: 5 },
  { key: 'month', label: '月', tradingDays: 21 },
  { key: 'quarter', label: '3 月', tradingDays: 63 },
  { key: 'halfYear', label: '6 月', tradingDays: 126 },
  { key: 'year', label: '12 月', tradingDays: 250 }
];

/**
 * 按交易日切片算出各区间的收益。
 *
 * <p>区间收益 = 区间末日净值 / 区间首日净值 - 1：区间首日是这一段的起点，
 * 它当天的涨跌属于区间内，不该被算到上一个区间去。基准用日收益复利累乘，
 * 与区间收益同口径。</p>
 *
 * <p>数据不足的档位**整档不返回**：给出 0 或 null 会让人以为「这段时间没赚钱」，
 * 而真实情况是「还没攒够天数」。</p>
 *
 * @param {Array<{tradeDate?: string, totalValue?: number, dailyReturn?: number|null, benchmarkDailyReturn?: number|null}>} points 每日净值点（按日期升序）
 * @returns {Array<{key: string, label: string, tradingDays: number, from: string, to: string, strategyReturn: number|null, benchmarkReturn: number|null, excessReturn: number|null, maxDrawdown: number|null, winRate: number|null, days: number}>}
 */
export function computePeriodReturns(points) {
  const rows = (points || [])
    .filter((point) => point?.tradeDate && Number.isFinite(Number(point.totalValue)))
    .map((point) => ({
      date: String(point.tradeDate),
      value: Number(point.totalValue),
      return: point.dailyReturn == null ? null : Number(point.dailyReturn),
      benchmarkReturn: point.benchmarkDailyReturn == null ? null : Number(point.benchmarkDailyReturn)
    }));
  if (!rows.length) return [];

  return PERIOD_OPTIONS.flatMap((option) => {
    const size = option.tradingDays;
    // 至少要有 size 个交易日的净值点，才能算出「最近 size 个交易日」这一段。
    if (rows.length < size) return [];
    const window = rows.slice(rows.length - size);
    const first = window[0];
    const last = window[window.length - 1];
    if (!(first.value > 0)) return [];

    /*
     * 区间基数取「首日之前那个交易日」的净值。
     *
     * <p>每个净值点的 dailyReturn 是「当日总权益 / 上一日总权益 - 1」，
     * 所以「最近 5 个交易日」的收益应当包含这 5 天各自的涨跌。若拿首日净值当基数，
     * 首日当天的涨跌就被漏掉了，区间收益会系统性偏低一天。</p>
     */
    const baseIndex = rows.length - size - 1;
    const base = baseIndex >= 0 ? rows[baseIndex] : null;
    const strategyReturn = base && base.value > 0
      ? last.value / base.value - 1
      : last.value / first.value - 1;
    const benchmarkReturns = window
      .map((row) => row.benchmarkReturn)
      .filter((value) => value != null && Number.isFinite(Number(value)));
    const benchmarkReturn = benchmarkReturns.length
      ? benchmarkReturns.reduce((acc, value) => acc * (1 + value), 1) - 1
      : null;

    // 区间最大回撤：区间内从峰值回落的最大幅度。
    let peak = first.value;
    let maxDrawdown = 0;
    for (const row of window) {
      if (row.value > peak) peak = row.value;
      const drawdown = row.value / peak - 1;
      if (drawdown < maxDrawdown) maxDrawdown = drawdown;
    }

    const dailyReturns = window
      .map((row) => row.return)
      .filter((value) => value != null && Number.isFinite(Number(value)));
    const winRate = dailyReturns.length
      ? dailyReturns.filter((value) => value > 0).length / dailyReturns.length
      : null;

    return [{
      key: option.key,
      label: option.label,
      tradingDays: size,
      from: first.date,
      to: last.date,
      days: window.length,
      strategyReturn,
      benchmarkReturn,
      excessReturn: benchmarkReturn == null ? null : strategyReturn - benchmarkReturn,
      maxDrawdown,
      winRate,
      bestDay: dailyReturns.length ? Math.max(...dailyReturns) : null,
      worstDay: dailyReturns.length ? Math.min(...dailyReturns) : null
    }];
  });
}

/**
 * 会话「盈亏」列的排序比较器：按总盈亏金额（pnl）排。
 *
 * <p>该列同时展示金额和百分比，但排序只认金额：用户要回答的是「哪一笔虚拟盘
 * 亏得最多 / 赚得最多」，而不是「收益率谁的数字更大」。按百分比排会让大资金
 * 小回撤的会话压过小资金大回撤的会话，与直觉相反。</p>
 *
 * <p>没有盈亏数据的会话（还没划拨、行情未估值）统一沉底：无论升序还是降序，
 * 它们都不该插在有盈亏的行中间，否则排序结果看着像随机跳动。</p>
 *
 * @param {{pnl?: number|null}} left 左会话
 * @param {{pnl?: number|null}} right 右会话
 * @returns {number} 负数表示 left 应排在前面
 */
export function compareSessionPnl(left, right) {
  const leftValue = Number(left?.pnl);
  const rightValue = Number(right?.pnl);
  const leftMissing = left?.pnl == null || !Number.isFinite(leftValue);
  const rightMissing = right?.pnl == null || !Number.isFinite(rightValue);
  if (leftMissing && rightMissing) return 0;
  if (leftMissing) return 1;
  if (rightMissing) return -1;
  return leftValue - rightValue;
}

/**
 * 按总盈亏金额给会话列表排序。
 *
 * <p>排序在页面侧完成，而不是交给 antd 的内置 sorter：内置 sorter 在降序时会把
 * 比较结果整体取反，于是「没有盈亏数据」的会话会从沉底变成置顶，用户一点降序
 * 就看到一堆 '--' 排在最前面，没法读。这里自己排，保证缺数据的行永远在末尾。</p>
 *
 * @param {Array<{pnl?: number|null}>} rows 会话行
 * @param {'ascend'|'descend'|null|undefined} order 排序方向；为空表示保持原序
 * @returns {Array} 排好序的新数组（不修改入参）
 */
export function sortSessionsByPnl(rows, order) {
  const list = (rows || []).slice();
  if (!order) return list;

  const valued = [];
  const missing = [];
  list.forEach((row) => {
    const value = Number(row?.pnl);
    if (row?.pnl == null || !Number.isFinite(value)) {
      missing.push(row);
    } else {
      valued.push(row);
    }
  });

  // 比较逻辑统一走 compareSessionPnl，避免两处各写一份排序规则后走偏。
  valued.sort(compareSessionPnl);
  if (order === 'descend') valued.reverse();
  return [...valued, ...missing];
}
