import React, { useMemo } from 'react';
import { computePeriodReturns } from '../pages/simulatorMetrics';

/**
 * 模拟交易 · 历史收益
 *
 * <p>回答「最近一段时间赚了多少」：按交易日给出日/周/月/3月/6月/12月各档收益，
 * 每档同时给出策略、同期基准与超额收益。</p>
 *
 * <p>视觉复用「策略表现对比」的类名（sim-cmp-*），两个面板是同一套语言，
 * 读者不需要学新东西；折叠行的三角也用原生 details/summary，与详情里的
 * 「展开全部指标」一致。</p>
 *
 * <p>数据不足的档位整档不显示：给出 0 或 null 会让人以为「这段时间没赚钱」，
 * 而真实情况是「还没攒够交易日」。</p>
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
 * 历史收益面板（不含折叠标题）。
 *
 * <p>折叠标题由页面统一渲染成并排的一行，两个面板各自全宽展开：
 * 放进 details 里会被 flex 容器按标题宽度收窄，面板只剩左侧一条、
 * 右侧大片空白。</p>
 */
export default function SimulatorHistoryReturns({
  points = [],
  benchmarkName = '沪深300'
}) {
  const periods = useMemo(() => computePeriodReturns(points), [points]);

  if (!periods.length) return null;

  const longest = periods[periods.length - 1];

  return (
    <div className="sim-history-panel" data-testid="simulator-history-returns">
          <div className="sim-cmp-head">
            <span className="sim-cmp-title">历史收益</span>
            <span className="sim-cmp-warning">各区间口径不同，收益不可直接相加</span>
          </div>

          <div className="sim-history-band">
            {periods.map((period) => (
              <div className="sim-cmp-cell" key={period.key}>
                <p className="sim-cmp-label">
                  {period.label}
                  <span className="sim-history-days">{period.tradingDays} 日</span>
                </p>
                <div className="sim-cmp-pair">
                  <div className="sim-cmp-side">
                    <span className="sim-cmp-side-name">策略</span>
                    <span className={`sim-cmp-value ${directionClass(period.strategyReturn)}`}>
                      {percent(period.strategyReturn)}
                    </span>
                  </div>
                  <div className="sim-cmp-side">
                    <span className="sim-cmp-side-name" title={benchmarkName}>{benchmarkName}</span>
                    <span className={`sim-cmp-value is-small ${directionClass(period.benchmarkReturn)}`}>
                      {percent(period.benchmarkReturn)}
                    </span>
                  </div>
                  <div className="sim-cmp-side">
                    <span className="sim-cmp-side-name">超额</span>
                    <span className={`sim-cmp-value is-small ${directionClass(period.excessReturn)}`}>
                      {percent(period.excessReturn)}
                    </span>
                  </div>
                </div>
              </div>
            ))}
          </div>

          <div className="sim-cmp-verdict">
            <span className="sim-cmp-verdict-bar" aria-hidden="true" />
            <div>
              {longest.excessReturn == null ? (
                <span>尚无{benchmarkName}数据，无法判断是否跑赢基准。</span>
              ) : (
                <span>
                  {longest.label}策略 <strong className={directionClass(longest.strategyReturn)}>
                    {percent(longest.strategyReturn)}
                  </strong>、同期{benchmarkName}{' '}
                  <strong className={directionClass(longest.benchmarkReturn)}>
                    {percent(longest.benchmarkReturn)}
                  </strong>，超额{' '}
                  <strong className={directionClass(longest.excessReturn)}>
                    {percent(longest.excessReturn)}
                  </strong>
                  ——{longest.excessReturn >= 0
                    ? '收益为负是行情所致，不是策略失效。'
                    : '策略落后于基准，需要检查选股与执行。'}
                </span>
              )}
              {' '}已推进 {longest.days} 个交易日；12 月需 250 个交易日，数据不足故不显示。
            </div>
          </div>

          <details className="sim-cmp-detail">
            <summary>展开全部指标</summary>
            <div className="sim-history-detail-head">
              <span>指标</span>
              {periods.map((period) => <span key={period.key}>{period.label}</span>)}
            </div>
            {[
              { label: '区间收益', pick: (p) => p.strategyReturn },
              { label: `同期${benchmarkName}`, pick: (p) => p.benchmarkReturn },
              { label: '超额收益', pick: (p) => p.excessReturn },
              { label: '区间最大回撤', pick: (p) => p.maxDrawdown },
              { label: '日胜率', pick: (p) => p.winRate, ratio: true },
              { label: '区间起止', pick: (p) => `${String(p.from).slice(5)} ~ ${String(p.to).slice(5)}`, plain: true }
            ].map((row) => (
              <div className="sim-history-detail-row" key={row.label}>
                <span className="sim-cmp-detail-label">{row.label}</span>
                {periods.map((period) => {
                  const value = row.pick(period);
                  return (
                    <span
                      className={`sim-cmp-detail-value${row.plain ? '' : ` ${directionClass(value)}`}`}
                      key={`${row.label}-${period.key}`}
                    >
                      {row.plain ? value : row.ratio ? percent(value, { sign: false }) : percent(value)}
                    </span>
                  );
                })}
              </div>
            ))}
        </details>
    </div>
  );
}
