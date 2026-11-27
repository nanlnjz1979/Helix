import React from 'react';
import { Tooltip } from 'antd';
import '../pages/simulatorComparison.css';
import {
  ANNUALIZATION_MIN_DAYS,
  computeBenchmarkReturn,
  computeExcessReturn,
  computeIntervalMetrics,
  resolveAnnualizedMetrics
} from '../pages/simulatorMetrics';

/**
 * 模拟会话 · 回测与虚拟实盘的表现对比。
 *
 * <p>为什么比「超额收益」而不是绝对收益：模拟会话与源回测是两个独立账户，
 * 区间也不重叠。实盘在下跌行情里亏 0.17%、同期基准跌 5.67%，是策略跑赢 5.51%；
 * 只看绝对收益会把「行情不利」误读成「策略失效」，进而误杀好策略。</p>
 *
 * <p>为什么年化指标不显示数值：不满一年的年化夏普置信区间可以跨过 0，
 * 区分不出策略好坏。样本不足时只给区间指标，年化类指标显示还需多少天。</p>
 */

/** 百分比格式化；null 表示不可用。 */
function percent(value, { sign = true, digits = 2 } = {}) {
  if (value == null || !Number.isFinite(Number(value))) return '--';
  const number = Number(value) * 100;
  const prefix = sign && number > 0 ? '+' : '';
  return `${prefix}${number.toFixed(digits)}%`;
}

/** 方向色类名：正红负绿（A股口径）。 */
function directionClass(value) {
  if (value == null || !Number.isFinite(Number(value))) return 'is-na';
  const number = Number(value);
  if (number > 0) return 'is-rise';
  if (number < 0) return 'is-fall';
  return 'is-flat';
}

/**
 * 单个对比格：上面一个指标名，下面回测与实盘两个数。
 */
function MetricCell({ label, hint, backtest, simulator, tone = 'plain', star = false }) {
  const render = (value) => {
    if (value == null) return <span className="is-na">--</span>;
    if (tone === 'plain') return <span>{value}</span>;
    return <span className={directionClass(typeof value === 'number' ? value : null)}>{value}</span>;
  };
  return (
    <div className={`sim-cmp-cell${star ? ' is-star' : ''}`}>
      <div className="sim-cmp-label">
        {label}
        {star ? <i aria-hidden="true">★</i> : null}
        {hint ? (
          <Tooltip title={hint}>
            <span className="sim-cmp-hint" aria-label={hint}>?</span>
          </Tooltip>
        ) : null}
      </div>
      <div className="sim-cmp-pair">
        <div className="sim-cmp-side">
          <span className="sim-cmp-side-name">回测</span>
          <span className="sim-cmp-value">{render(backtest)}</span>
        </div>
        <div className="sim-cmp-side is-sim">
          <span className="sim-cmp-side-name">实盘</span>
          <span className="sim-cmp-value">{render(simulator)}</span>
        </div>
      </div>
    </div>
  );
}

/**
 * 构造对比数据：把回测曲线与实盘曲线换算成同口径指标。
 *
 * @param {Array} backtestPoints 回测 equityCurve 点（含 date / marketValue）
 * @param {Array} simulatorPoints 实盘 equityCurve 点（含 tradeDate / totalValue / dailyReturn / benchmarkDailyReturn）
 * @param {number} initialCapital 实盘账户起始资金
 */
export function buildComparison(backtestSeries, simulatorPoints, initialCapital) {
  const backtestCurve = Array.isArray(backtestSeries) ? backtestSeries : backtestSeries?.equityCurve || [];
  const backtestBenchmarkCurve = Array.isArray(backtestSeries)
    ? []
    : backtestSeries?.benchmarkCurve || [];

  const backtestRows = backtestCurve
    .filter((point) => point?.date && Number.isFinite(Number(point?.marketValue)))
    .map((point) => ({
      date: String(point.date),
      value: Number(point.marketValue),
      return: point.dailyReturn == null ? null : Number(point.dailyReturn)
    }));

  const simulatorRows = (simulatorPoints || [])
    .filter((point) => point?.tradeDate && Number.isFinite(Number(point?.totalValue)))
    .map((point) => ({
      date: String(point.tradeDate),
      value: Number(point.totalValue),
      return: point.dailyReturn == null ? null : Number(point.dailyReturn),
      benchmarkReturn: point.benchmarkDailyReturn == null ? null : Number(point.benchmarkDailyReturn)
    }));

  const backtestInterval = computeIntervalMetrics(backtestRows);
  const simulatorInterval = computeIntervalMetrics(simulatorRows);
  const backtestAnnual = resolveAnnualizedMetrics(backtestRows);
  const simulatorAnnual = resolveAnnualizedMetrics(simulatorRows);

  // 基准：回测侧用已存的 benchmarkCurve（与回测同源），实盘侧用推进时落库的当日基准收益。
  const backtestBenchmarkReturn = computeBenchmarkReturn(
    backtestBenchmarkCurve.map((point) => ({ benchmarkReturn: point?.dailyReturn }))
  );
  const simulatorBenchmarkReturn = computeBenchmarkReturn(simulatorRows);

  return {
    backtest: {
      days: backtestInterval?.days ?? 0,
      interval: backtestInterval,
      annual: backtestAnnual,
      benchmarkReturn: backtestBenchmarkReturn,
      excessReturn: computeExcessReturn(backtestInterval?.totalReturn, backtestBenchmarkReturn)
    },
    simulator: {
      days: simulatorInterval?.days ?? 0,
      interval: simulatorInterval,
      annual: simulatorAnnual,
      benchmarkReturn: simulatorBenchmarkReturn,
      excessReturn: computeExcessReturn(simulatorInterval?.totalReturn, simulatorBenchmarkReturn)
    }
  };
}

export default function SimulatorComparison({
  comparison,
  simulatorTradeCount = 0,
  backtestTradeCount = null,
  benchmarkName = '沪深300'
}) {
  if (!comparison || !comparison.backtest.days || !comparison.simulator.days) return null;

  const { backtest, simulator } = comparison;
  const interval = { backtest: backtest.interval, simulator: simulator.interval };
  const annual = { backtest: backtest.annual, simulator: simulator.annual };
  const lockedHint = `样本不足 ${ANNUALIZATION_MIN_DAYS} 个交易日时，年化指标没有统计意义`;

  const rows = [
    {
      key: 'total',
      label: '累计收益',
      hint: '区间内累计收益；两侧区间不同，不能直接比大小，看超额收益',
      backtest: percent(interval.backtest?.totalReturn),
      simulator: percent(interval.simulator?.totalReturn),
      raw: { backtest: interval.backtest?.totalReturn, simulator: interval.simulator?.totalReturn },
      tone: 'direction'
    },
    {
      key: 'benchmark',
      label: `同期${benchmarkName}`,
      hint: '与策略同区间的基准收益。基准不同就会把行情差异算到策略头上',
      backtest: percent(backtest.benchmarkReturn),
      simulator: percent(simulator.benchmarkReturn),
      raw: { backtest: backtest.benchmarkReturn, simulator: simulator.benchmarkReturn },
      tone: 'direction'
    },
    {
      key: 'excess',
      label: '超额收益',
      hint: '策略跑赢基准的部分。跨区间比较时这是最该看的指标',
      backtest: percent(backtest.excessReturn),
      simulator: percent(simulator.excessReturn),
      raw: { backtest: backtest.excessReturn, simulator: simulator.excessReturn },
      tone: 'direction',
      star: true
    },
    {
      key: 'drawdown',
      label: '最大回撤',
      hint: '区间内最大回撤，不依赖年化外推，样本够了就可比',
      backtest: percent(interval.backtest?.maxDrawdown, { sign: false }),
      simulator: percent(interval.simulator?.maxDrawdown, { sign: false }),
      raw: { backtest: interval.backtest?.maxDrawdown, simulator: interval.simulator?.maxDrawdown },
      tone: 'direction'
    }
  ];

  const detailRows = [
    {
      label: '年化波动',
      backtest: percent(interval.backtest?.annualizedVolatility, { sign: false }),
      simulator: percent(interval.simulator?.annualizedVolatility, { sign: false })
    },
    {
      label: '日胜率',
      backtest: percent(interval.backtest?.winRate, { sign: false }),
      simulator: percent(interval.simulator?.winRate, { sign: false })
    },
    {
      label: '最好单日',
      backtest: percent(interval.backtest?.bestDay),
      simulator: percent(interval.simulator?.bestDay)
    },
    {
      label: '最差单日',
      backtest: percent(interval.backtest?.worstDay),
      simulator: percent(interval.simulator?.worstDay)
    },
    {
      label: '年化收益',
      backtest: annual.backtest.available ? percent(annual.backtest.annualizedReturn) : '--',
      simulator: annual.simulator.available
        ? percent(annual.simulator.annualizedReturn)
        : `还需 ${annual.simulator.remaining} 个交易日`,
      locked: !annual.simulator.available
    },
    {
      label: '夏普比率',
      backtest: annual.backtest.available ? annual.backtest.sharpe?.toFixed(2) ?? '--' : '--',
      simulator: annual.simulator.available
        ? annual.simulator.sharpe?.toFixed(2) ?? '--'
        : `还需 ${annual.simulator.remaining} 个交易日`,
      locked: !annual.simulator.available
    },
    {
      label: '成交笔数',
      backtest: backtestTradeCount == null ? '--' : String(backtestTradeCount),
      simulator: String(simulatorTradeCount)
    }
  ];

  return (
    <div className="sim-cmp" data-testid="simulator-comparison">
      <div className="sim-cmp-head">
        <span className="sim-cmp-title">策略表现对比</span>
        <span className="sim-cmp-warning">
          回测与实盘区间不重叠，差异可能来自行情而非策略
        </span>
      </div>

      <div className="sim-cmp-band">
        {rows.map((row) => (
          <MetricCell
            key={row.key}
            label={row.label}
            hint={row.hint}
            star={row.star}
            tone={row.tone}
            backtest={row.backtest}
            simulator={row.simulator}
          />
        ))}
      </div>

      <div className="sim-cmp-verdict">
        <span className="sim-cmp-verdict-bar" aria-hidden="true" />
        <div>
          {simulator.excessReturn == null ? (
            <span>实盘尚无基准数据，无法判断是否跑赢{benchmarkName}。</span>
          ) : (
            <span>
              实盘累计 <strong>{percent(interval.simulator?.totalReturn)}</strong>、同期{benchmarkName}{' '}
              <strong>{percent(simulator.benchmarkReturn)}</strong>，超额{' '}
              <strong className={directionClass(simulator.excessReturn)}>
                {percent(simulator.excessReturn)}
              </strong>
              ——{simulator.excessReturn >= 0
                ? '收益为负是行情所致，不是策略失效。'
                : '策略落后于基准，需要检查选股与执行。'}
            </span>
          )}
          {' '}实盘仅 {simulator.days} 个交易日（年化需 {ANNUALIZATION_MIN_DAYS} 天），
          未达样本量前不显示年化收益与夏普，避免把噪声读成结论。
        </div>
      </div>

      <details className="sim-cmp-detail">
        <summary>展开全部指标</summary>
        <div className="sim-cmp-detail-head">
          <span>指标</span><span>回测</span><span>虚拟实盘</span>
        </div>
        {detailRows.map((row) => (
          <div className="sim-cmp-detail-row" key={row.label}>
            <span className="sim-cmp-detail-label">{row.label}</span>
            <span className="sim-cmp-detail-value">{row.backtest}</span>
            <span className={`sim-cmp-detail-value${row.locked ? ' is-locked' : ''}`}>
              {row.simulator}
            </span>
          </div>
        ))}
      </details>
    </div>
  );
}
