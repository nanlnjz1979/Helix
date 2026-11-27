import React, { useEffect, useMemo, useRef } from 'react';
import { Empty, Tooltip } from 'antd';
import '../pages/simulatorTimeline.css';

/**
 * 模拟交易 · 交易日时间轴
 *
 * 每个交易日一个球：上方日期、下方收益率，球色表达当日交易情况
 * —— 有买入为红球，有卖出为绿球，两者都有为半红半绿，无买卖为阳色空心。
 *
 * 数据全部来自后端 /simulator/sessions/{id}/timeline（真实交易日历 + 成交流水 + 净值曲线）。
 * 前端不按工作日推算交易日，否则会把周末和法定节假日算进去。
 */

/** 球色分类：与后端返回的当日买卖笔数一一对应。 */
export function timelineBallKind(day) {
  if (!day) return 'is-future';
  if (day.state === 'pending') return 'is-pending';
  if (day.state === 'future') return 'is-future';
  const buy = Number(day.buyCount) || 0;
  const sell = Number(day.sellCount) || 0;
  if (buy > 0 && sell > 0) return 'is-both';
  if (buy > 0) return 'is-buy';
  if (sell > 0) return 'is-sell';
  return 'is-none';
}

/**
 * 球内标记。
 *
 * <p>单一方向用单个字母；买有卖时写「买N卖N」——球面本身按笔数比例分成红绿两半，
 * 文字把两侧数量说清楚，比例与数字互为佐证。</p>
 */
function ballMark(day) {
  if (!day) return '';
  if (day.state === 'pending') return '';
  if (day.state === 'future') return '';
  const buy = Number(day.buyCount) || 0;
  const sell = Number(day.sellCount) || 0;
  // 混合球的球面被扇形分割线切开，放文字会读不清，因此只留方向标记，
  // 笔数在下方摘要行（买 N · 卖 N）里说。
  if (buy > 0 && sell > 0) return '';
  if (buy > 0) return 'B';
  if (sell > 0) return 'S';
  return '';
}

/** 球的悬浮说明：把当日买卖笔数说清楚，便于读屏与悬停。 */
export function timelineDayDescription(day) {
  if (!day) return '';
  const date = day.date;
  if (day.state === 'pending') return `${date} 行情待发布`;
  if (day.state === 'future') return `${date} 尚未推进`;
  const buy = Number(day.buyCount) || 0;
  const sell = Number(day.sellCount) || 0;
  if (buy > 0 && sell > 0) return `${date} 买入 ${buy} 笔 · 卖出 ${sell} 笔`;
  if (buy > 0) return `${date} 买入 ${buy} 笔`;
  if (sell > 0) return `${date} 卖出 ${sell} 笔`;
  return `${date} 当日无买卖`;
}

/**
 * 时间轴上的日期写法。
 *
 * <p>完整日期「2026-03-12」有 10 个字符，节点宽度被它撑到 92px，
 * 一屏放不下十来个交易日。年份对「看最近这一段」没有帮助，
 * 这里默认只显示「03-12」，需要完整日期时用 title 兜底。</p>
 *
 * @param {string} date 完整日期 YYYY-MM-DD
 * @returns {string} 紧凑日期
 */
export function formatTimelineDate(date) {
  const value = String(date || '');
  const match = value.match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if (!match) return value;
  const [, , month, day] = match;
  return `${month}-${day}`;
}

/** 收益率展示：小数比率转百分比；不可计算值显示 --，不显示 0。 */
function formatRate(rate) {
  if (rate == null || rate === '') return '--';
  const number = Number(rate);
  if (!Number.isFinite(number)) return '--';
  const percent = number * 100;
  const sign = percent > 0 ? '+' : '';
  return `${sign}${percent.toFixed(2)}%`;
}

/**
 * 卖出笔数对应的角度（度）。
 *
 * <p>混合球按当日买卖笔数做扇形分割：卖出占的角度 = 卖出笔数 / 总笔数 × 360°。
 * 「买 3 卖 1」→ 卖出 90°、买入 270°，球面两块扇形面积与笔数成正比。</p>
 */
function sellAngle(day) {
  const buy = Number(day?.buyCount) || 0;
  const sell = Number(day?.sellCount) || 0;
  const total = buy + sell;
  if (total <= 0) return '180deg';
  return `${(sell / total) * 360}deg`;
}

export default function SimulatorTimeline({
  days = [],
  selectedDate,
  onSelect,
  unavailable = false,
  emptyHint = '暂无交易日数据'
}) {
  const trackRef = useRef(null);

  // 已推进的最后一天：时间轴的视觉锚点。
  // 右侧的「未到」交易日可能有一两百个，把它们全部铺开会把已推进的日期挤出视口，
  // 让人一眼看到的全是「未到」。因此以已推进末日为锚，右边只留少量未来日，
  // 更多未来日用省略号表示「右边还有，可以继续滑」。
  const anchorDate = useMemo(() => {
    let last = null;
    for (const day of days) {
      if (day?.state === 'advanced' && (!last || day.date > last)) last = day.date;
    }
    return last;
  }, [days]);

  const hasMoreFuture = useMemo(
    () => days.some((day) => day?.state === 'future' || day?.state === 'pending'),
    [days]
  );

  // 把锚点滚到视口中间：左边露出已推进的历史供回看，右边留出未来区。
  // 只在锚点或天数变化时滚动，避免用户手动滑动后被自动复位。
  useEffect(() => {
    const track = trackRef.current;
    if (!track || !anchorDate) return;
    const node = track.querySelector(`[data-date="${anchorDate}"]`);
    if (!node) return;
    const target = node.offsetLeft - (track.clientWidth - node.offsetWidth) / 2;
    track.scrollLeft = Math.max(0, target);
  }, [anchorDate, days.length]);

  if (unavailable) {
    return (
      <Empty
        image={Empty.PRESENTED_IMAGE_SIMPLE}
        description="交易日历暂不可用，无法生成交易日时间轴"
      />
    );
  }
  if (!days.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={emptyHint} />;
  }

  return (
    <div>
      <div
        className="sim-timeline"
        role="tablist"
        aria-label="交易日时间轴"
        ref={trackRef}
        data-testid="simulator-timeline-track"
      >
        {days.map((day) => {
          const kind = timelineBallKind(day);
          const isSelected = selectedDate === day.date;
          const rate = day.dailyReturn;
          const rateClass = rate == null
            ? ''
            : Number(rate) > 0 ? 'sim-rise' : Number(rate) < 0 ? 'sim-fall' : '';
          const count = Number(day.tradeCount) || 0;
          const buy = Number(day.buyCount) || 0;
          const sell = Number(day.sellCount) || 0;
          const countText = day.state === 'advanced'
            ? (count > 0
                ? (buy > 0 && sell > 0
                    // 混合日：买卖两侧各自染自己的方向色，与球面扇形呼应
                    ? <span><span className="sim-fall">卖 {sell}</span> · <span className="sim-rise">买 {buy}</span></span>
                    : buy > 0
                      ? <span className="sim-rise">买 {buy}</span>
                      : <span className="sim-fall">卖 {sell}</span>)
                : '无成交')
            : day.state === 'pending' ? '待发布' : '未到';
          return (
            <button
              type="button"
              key={day.date}
              className={`sim-timeline-node ${kind}${isSelected ? ' is-selected' : ''}`}
              data-date={day.date}
              data-anchor={day.date === anchorDate ? 'true' : undefined}
              role="tab"
              aria-selected={isSelected ? 'true' : 'false'}
              aria-label={timelineDayDescription(day)}
              onClick={() => onSelect && onSelect(day.date)}
            >
              <span className="sim-timeline-connector" aria-hidden="true" />
              <span className="sim-timeline-date" title={day.date}>
                {formatTimelineDate(day.date)}
              </span>
              <span className="sim-timeline-row">
                <Tooltip title={timelineDayDescription(day)}>
                  <span
                    className="sim-timeline-ball"
                    style={{ '--sell-angle': sellAngle(day) }}
                  >
                    {ballMark(day)}
                  </span>
                </Tooltip>
              </span>
              <span className={`sim-timeline-rate ${rateClass}`}>
                {day.state === 'advanced' ? formatRate(rate) : day.state === 'pending' ? '待发布' : '未到'}
              </span>
              <span className="sim-timeline-count">{countText}</span>
            </button>
          );
        })}
        {hasMoreFuture ? (
          <span
            className="sim-timeline-more"
            data-testid="simulator-timeline-more"
            aria-hidden="true"
            title="右侧还有更多未到的交易日，可向右滑动查看"
          >
            …
          </span>
        ) : null}
      </div>
      <div className="sim-timeline-legend">
        <span><i style={{ background: 'var(--hx-rise)' }} />当日买入</span>
        <span><i style={{ background: 'var(--hx-fall)' }} />当日卖出</span>
        <span><i style={{ background: 'conic-gradient(from 0deg, var(--hx-fall) 0deg 90deg, var(--hx-rise) 90deg 360deg)' }} />有买有卖（按笔数分扇形）</span>
        <span>
          <i style={{
            background: 'repeating-linear-gradient(45deg, color-mix(in srgb, var(--hx-rise) 26%, transparent) 0 3px, transparent 3px 8px)',
            border: '1.5px solid var(--hx-rise)'
          }} />
          无买卖（阳色）
        </span>
        <span>
          <i style={{
            background: 'color-mix(in srgb, var(--hx-wait) 12%, transparent)',
            border: '1.5px dashed var(--hx-wait)'
          }} />
          待发布
        </span>
      </div>
    </div>
  );
}
