import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Card, Empty, Radio, Segmented, Select, Space, Statistic, Tooltip, Typography } from 'antd';
import { DownOutlined, LeftOutlined, ReloadOutlined, RightOutlined } from '@ant-design/icons';
import { typedCongestionClient } from '../services/typedHelixApi';
import useThemePreference from '../theme/useThemePreference';
import SwConstituentsDrawer from './SwConstituentsDrawer';
import SwCandidatesPanel from './SwCandidatesPanel';
import './SwCongestion.css';

const { Text, Title } = Typography;

// 极端拥挤阈值：与 stockdata 侧口径一致（分位 >= 80 视为拥挤）。
const CONGESTION_THRESHOLD = 80;
// 悬停滚动速度：约 120px/秒，避免箭头掠过时一次滚动过多。
const AUTO_SCROLL_SPEED = 120;
const AUTO_SCROLL_MAX_FRAME_MS = 50;
// 指标：指标1 等权换手率分位、指标2 成交额占比分位、板块周期状态。
// 周期状态不是分位，而是「拥挤度水平 × 价格方向」的离散状态，
// 走单独的数据源（/congestion/cycle）与单独的上色规则。
const METRICS = [
  { key: 'turnoverRateFQuantile', label: '等权换手率分位', short: '换手分位' },
  { key: 'amountCongestionQuantile', label: '成交额占比分位', short: '占比分位' },
  { key: 'phase', label: '板块周期状态', short: '周期状态' },
  { key: 'divergence', label: '趋势 × 拥挤背离', short: '背离扫描' },
  { key: 'candidates', label: '板块机会筛选', short: '机会筛选' }
];
// 指标字段 → 接口里的"当日值"字段。显式映射比拼字符串可靠，也避免两处各拼一次。
const LATEST_KEYS = {
  turnoverRateFQuantile: 'latestTurnoverRateFQuantile',
  amountCongestionQuantile: 'latestAmountCongestionQuantile'
};
const DAY_OPTIONS = [20, 30, 60, 120, 250];
/**
 * 拥挤度分位档：热力图上色、图例、筛选条共用这一张表。
 *
 * 之前筛选条只给了 3 档（<40 / 40–80 / ≥80），而热力图是 6 色分档，
 * 同一屏上两套刻度对不上：用户看着蓝格问「为什么筛选条里没有这一档」。
 * 现在档位与颜色同源——加一档颜色，筛选条自动多一档。
 *
 * 边界与 heatBand 一致：0–20 / 20–40 / 40–60 / 60–80 / 80–90 / 90+。
 * extreme 标记出 ≥80 的极端拥挤档（统计卡的口径）。
 */
const QUANTILE_FILTER_BANDS = [
  { key: 'b0', label: '极低 <20', min: 0, max: 20 },
  { key: 'b1', label: '偏低 20–40', min: 20, max: 40 },
  { key: 'b2', label: '中性 40–60', min: 40, max: 60 },
  { key: 'b3', label: '偏热 60–80', min: 60, max: 80 },
  { key: 'b4', label: '拥挤 80–90', min: 80, max: 90, extreme: true },
  { key: 'b5', label: '极热 ≥90', min: 90, max: Infinity, extreme: true }
];
/** 分组列表默认收起：统计条已经能看出全局分布，展开是按需动作。 */
const CYCLE_GROUPS_COLLAPSED_BY_DEFAULT = true;

// 周期状态：拥挤度水平 × 价格方向，顺序即风险由高到低。
// 口径由 stockdata 统一计算（backend/stocks/sw_cycle.py），前端只做展示与配色。
//
// 这张表是四个视图唯一的色板：周期状态的格子、筛选条段、图例，
// 以及背离视图的格子、矩阵格、榜单标签都从这里取色。
// 明暗各一套底色与文字色，文字色直接配对，不再靠「深色底配白字」的
// 临时判断——那样会在主升这种中间色上压出浅字浅底的组合。
const PHASES = ['退潮', '主升', '降温', '启动', '预热', '冰点'];
const PHASE_COLORS = {
  退潮: { bg: '#d14137', fg: '#ffffff', darkBg: '#b0392f', darkFg: '#ffffff' },
  主升: { bg: '#ef8a6e', fg: '#1f2937', darkBg: '#e07a5c', darkFg: '#1f2937' },
  降温: { bg: '#f6c489', fg: '#1f2937', darkBg: '#d4a63f', darkFg: '#1f2937' },
  启动: { bg: '#7fa6cf', fg: '#1f2937', darkBg: '#7fa6cf', darkFg: '#1f2937' },
  预热: { bg: '#c6dbf1', fg: '#1f2937', darkBg: '#41648f', darkFg: '#ffffff' },
  冰点: { bg: '#dfe7ee', fg: '#4a5b6b', darkBg: '#33475c', darkFg: '#dbe4ee' },
  // 「未知」是缺数据，不是真实状态：单独用斜纹底，
  // 避免和冰点这种真实状态混淆，也避免被当成空白格。
  未知: { bg: 'transparent', fg: '#8a97a6', darkBg: 'transparent', darkFg: '#8a97a6' }
};

// 周期状态图例顺序：退潮 → 冰点，与概要条一致。
const PHASE_LEGEND = ['退潮', '主升', '降温', '启动', '预热', '冰点'];

// 背离信号 → 相位：背离视图是周期状态的「决策语言」翻译，不是一套新语义。
// 有了这张映射，背离的颜色可以直接从周期色板取，
// 同一个状态在两个视图里必然是同一个颜色——切视图不跳色。
const DIVERGENCE_PHASES = {
  potential: '预热',
  trend: '启动',
  caution: '主升',
  cooling: '降温',
  risk: '退潮',
  cold: '冰点',
  unknown: '未知'
};

/** 背离信号 → 周期色板条目。 */
function signalColors(signal) {
  return PHASE_COLORS[DIVERGENCE_PHASES[signal]] || PHASE_COLORS['未知'];
}

// 极热强调色：主升且拥挤度 ≥90 时用比主升更深、比退潮更浅的一档红。
// 它是「主升内部」的强调，不新增状态，也不能和退潮撞色。
const EXTREME_CAUTION = { bg: '#b0472a', darkBg: '#a03f26', fg: '#ffffff' };

/** 背离信号 → 格子底色；极热（主升且 ≥90）用更深的一档红强调，
    语义是「比主升更接近反转」，仍不新增状态。 */
function divergenceColor(signal, dark, extreme) {
  if (signal === 'unknown') return 'transparent';
  if (extreme && signal === 'caution') {
    return dark ? EXTREME_CAUTION.darkBg : EXTREME_CAUTION.bg;
  }
  const colors = signalColors(signal);
  return dark ? colors.darkBg : colors.bg;
}

/** 背离信号 → 格子文字色。 */
function divergenceTextColor(signal, dark, extreme) {
  if (signal === 'unknown') return '#8a97a6';
  if (extreme && signal === 'caution') return EXTREME_CAUTION.fg;
  const colors = signalColors(signal);
  return dark ? colors.darkFg : colors.fg;
}

/** 背离信号 → 详情/图例的底色与文字色。
    与热力图格子同源：同一个信号在信号条、矩阵格、榜单标签、格子里
    必须是同一个颜色，否则用户会以为是两种状态。
    暗色用实色深底而不是 rgba 洗色：洗色叠在未知亮度的页面背景上会出现
    「浅底浅字」。实色底 + 配对文字色在任何页面背景下都成立。 */
function divergenceSoft(signal, dark) {
  if (signal === 'unknown') {
    return { background: 'transparent', color: '#8a97a6', border: '1px dashed #8a97a6' };
  }
  const colors = signalColors(signal);
  const background = dark ? colors.darkBg : colors.bg;
  return { background, color: dark ? colors.darkFg : colors.fg, border: `1px solid ${background}` };
}

function divergenceMark(signal) {
  return DIVERGENCE_SIGNALS[signal]?.mark || '·';
}

function divergenceLabel(signal) {
  return DIVERGENCE_SIGNALS[signal]?.label || '未知';
}

/** 涨跌百分比 → 前端展示文本；null 表示历史不足、算不出来。 */
function formatPercent(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  const number = Number(value);
  return `${number > 0 ? '+' : ''}${number.toFixed(2)}%`;
}

function errorText(error) {
  return error?.response?.data?.message || error?.response?.data?.code || error?.message || '请求失败，请稍后重试';
}

/**
 * 四个视图共用的档位筛选条。
 *
 * 一个视图只有一条筛选条，段的画法完全一致：
 *   底色 = 该档在当前视图里的状态色；
 *   段宽 = 该档行业数占全行业数的比例（面积即占比）；
 *   段内 = 「名称 数量 占比」，背离视图额外挂一个 5 日变化角标。
 * 四个视图共用这一段 DOM/样式，是为了让用户切换视图时
 * 手上和眼里都不用重新学一遍「这个条怎么读」。
 */
function FilterBar({ label, segments, activeKeys, onToggle }) {
  const total = segments.reduce((sum, segment) => sum + segment.count, 0);
  return (
    <div className="sw-congestion-filter-bar" role="group" aria-label={label}>
      {segments.map((segment) => {
        const share = total > 0 ? segment.count / total : 0;
        const active = activeKeys.has(segment.key);
        return (
          <button
            key={segment.key}
            type="button"
            className={`sw-congestion-filter-seg${active ? ' is-active' : ''}${segment.striped ? ' sw-congestion-cell-unknown' : ''}`}
            style={{
              // 用 backgroundColor 而不是 background 简写：简写会把 CSS 类里的
              // 斜纹 background-image 一起清掉，「未知」段就没有斜纹了。
              backgroundColor: segment.background,
              color: segment.color,
              // 宽度由 JS 按占比内联给出：面积即占比。
              width: `${Math.max(share * 100, segment.count > 0 ? 6 : 0)}%`
            }}
            aria-pressed={active}
            aria-label={`${segment.label} ${segment.count} 个行业`}
            title={`${segment.label} · ${segment.count} 个 · 占比 ${formatShare(share)} · 点击筛选（可多选）`}
            onClick={() => onToggle(segment.key)}
          >
            {/* 段内两行：上行名称、下行数量与占比。
                两行是四个视图共同的固定版式——空间再窄也只是行变高，
                不会出现「主升」被挤没、只剩一个数字的情况。
                各字段对读屏隐藏：按钮的可访问名已经是「名称 N 个行业」，
                逐段读会把「退潮 3 9.7%」连成一串。 */}
            <span className="sw-congestion-filter-label" aria-hidden="true">
              {/* 名称与区间之间可以断行（「拥挤」/「80–90」），
                  但区间内部必须整体呈现：断在中间会读成「80–」加「90」两个数。
                  破折号在换行规则里本身是可断点，所以要把区间显式标成不可断。 */}
              {splitLabel(segment.label)}
            </span>
            <span className="sw-congestion-filter-meta" aria-hidden="true">
              <span className="sw-congestion-filter-count">{segment.count}</span>
              <span className="sw-congestion-filter-share">{formatShare(share)}</span>
              {segment.delta !== undefined && segment.delta !== 0 && (
                <em className="sw-congestion-filter-delta">
                  {segment.delta > 0 ? `↑${segment.delta}` : `↓${-segment.delta}`}
                </em>
              )}
            </span>
          </button>
        );
      })}
    </div>
  );
}

/** 占比 → 百分比文本。小数位随量级收敛，避免窄段里挤一串零。 */
function formatShare(share) {
  if (!share) return '0%';
  const percent = share * 100;
  // 10% 以上取整就够，10% 以下保留一位小数。
  if (percent >= 10) return `${percent.toFixed(0)}%`;
  return `${percent.toFixed(1)}%`;
}

/**
 * 档位名称拆成「名称」与「区间」两段，区间不允许被断行。
 *
 * 档位名里带区间时（「拥挤 80–90」），名称可以换行到区间前面，
 * 但区间必须整体出现：断成「80–」加「90」会被读成两个数。
 * 破折号在 CSS 的换行规则里本身就是可断点，
 * 所以要把区间包进不可断的标记里。
 */
function splitLabel(label) {
  const text = String(label ?? '');
  // 匹配「80–90」「<20」「≥90」这类区间片段，保留原字符不改写文案。
  const match = text.match(/^(.*?)((?:[<≥≤]\s*\d+|\d+\s*[–\-~]\s*\d+))$/);
  if (!match) return text;
  return (
    <>
      {match[1]}
      <span className="sw-congestion-filter-range">{match[2]}</span>
    </>
  );
}

/**
 * 拥挤度分位色板：明暗各一套，顺序与 QUANTILE_FILTER_BANDS 一一对应。
 * 热力图格子、图例色块、筛选条段都从这里取色，三处永远不会对不上。
 */
const HEAT_PALETTES = {
  light: ['#e9f0f8', '#c6dbf1', '#f5f0d2', '#f6c489', '#ef8a6e', '#d14137'],
  dark: ['#17263a', '#1e4468', '#4d5227', '#8a5620', '#b0472a', '#c7362f']
};

/** 分位 → 颜色档。0-20 冷、20-40 偏冷、40-60 中性、60-80 偏热、80-90 热、90+ 极热。 */
function heatBand(value) {
  const index = QUANTILE_FILTER_BANDS.findIndex(
    (band) => value >= band.min && value < band.max
  );
  return index < 0 ? QUANTILE_FILTER_BANDS.length - 1 : index;
}

function heatColor(value, dark) {
  return heatBandColor(heatBand(value), dark);
}

/** 档位下标 → 色板取色。筛选条的段与热力图的格子必须同一套颜色。 */
function heatBandColor(bandIndex, dark) {
  const palette = HEAT_PALETTES[dark ? 'dark' : 'light'];
  return palette[Math.min(bandIndex, palette.length - 1)];
}

/** 档位下标 → 文字色。与 heatTextColor 同口径，保证段内数字可读。 */
function heatBandTextColor(bandIndex, dark) {
  if (dark) return bandIndex >= 2 ? '#f5f7fa' : '#dbe4ee';
  return bandIndex >= 5 ? '#ffffff' : '#1f2937';
}

/** 深色底上用浅字，浅色底上用深字，保证格内数字始终可读。 */
function heatTextColor(value, dark) {
  return heatBandTextColor(heatBand(value), dark);
}

/** 周期状态 → 格子底色。状态是离散枚举，没有连续数值可分档。 */
function phaseColor(phase, dark) {
  const color = PHASE_COLORS[phase] || PHASE_COLORS['未知'];
  if (color.bg === 'transparent') return 'transparent';
  return dark ? color.darkBg : color.bg;
}

/** 周期状态 → 格子文字色。深色底用浅字，浅色底用深字。 */
function phaseTextColor(phase, dark) {
  const color = PHASE_COLORS[phase] || PHASE_COLORS['未知'];
  if (color.bg === 'transparent') return color.fg;
  return dark ? color.darkFg : color.fg;
}

/** 周期状态的格内标记：一个字的状态码，避免整行塞中文名挤爆格子。 */
const PHASE_MARKS = {
  主升: '升',
  启动: '启',
  预热: '预',
  降温: '降',
  退潮: '退',
  冰点: '冰',
  未知: '?'
};

function phaseMark(phase) {
  return PHASE_MARKS[phase] || '·';
}

/** 把「日期轴下标 + 分位」的稀疏序列摊成等长数组，缺失位置留 null。 */
function toDense(series, length) {
  const dense = new Array(length).fill(null);
  if (!Array.isArray(series)) return dense;
  series.forEach((point) => {
    const index = Number(point?.[0]);
    const value = Number(point?.[1]);
    if (Number.isInteger(index) && index >= 0 && index < length && Number.isFinite(value)) {
      dense[index] = value;
    }
  });
  return dense;
}

/**
 * 把「日期轴下标 + 状态名」的稀疏序列摊成等长数组，缺失位置留 null。
 * 与 {@link toDense} 分开是因为状态名不是数字，走数值校验会被整段丢掉。
 */
function toDensePhases(series, length) {
  const dense = new Array(length).fill(null);
  if (!Array.isArray(series)) return dense;
  series.forEach((point) => {
    const index = Number(point?.[0]);
    const value = point?.[1];
    if (!Number.isInteger(index) || index < 0 || index >= length) return;
    if (value === null || value === undefined || value === '') return;
    dense[index] = String(value);
  });
  return dense;
}

// ---------------------------------------------------------------------------
// 背离扫描（趋势 × 拥挤背离）
// ---------------------------------------------------------------------------

/**
 * 六个背离信号：相位到「决策语言」的固定映射。
 *
 * 口径完全沿用 stockdata 的周期状态（拥挤度档 × 20 日方向），前端只做
 * 语义翻译与配色，不引入新阈值。order 是生命周期顺序（潜力 → 冰点）；
 * riskOrder 是风险优先排序（风险 → 冰点），两者用途不同、不可混用。
 */
export const DIVERGENCE_SIGNALS = {
  potential: {
    label: '潜力', mark: '潜', phase: '预热', order: 0, riskOrder: 2, key: true,
    hint: '趋势向上，拥挤度仍低。资金尚未形成共识，后续仍有增量空间。'
  },
  trend: {
    label: '顺势', mark: '顺', phase: '启动', order: 1, riskOrder: 3, key: false,
    hint: '趋势与资金同步上行，属于健康上行状态。'
  },
  caution: {
    label: '警惕', mark: '警', phase: '主升', order: 2, riskOrder: 1, key: true,
    hint: '趋势仍在，但交易已拥挤。追高性价比下降，注意量价背离。'
  },
  cooling: {
    label: '降温', mark: '降', phase: '降温', order: 3, riskOrder: 4, key: false,
    hint: '拥挤度从高位回落，价格仍偏弱。风险低于「风险」组。'
  },
  risk: {
    label: '风险', mark: '险', phase: '退潮', order: 4, riskOrder: 0, key: true,
    hint: '价格已回落，拥挤度仍高。资金尚未撤出，下行风险更大。'
  },
  cold: {
    label: '冰点', mark: '冰', phase: '冰点', order: 5, riskOrder: 5, key: false,
    hint: '价格与资金双冷，属于底部观察状态，不是买入信号。'
  },
  unknown: {
    label: '未知', mark: '?', phase: '未知', order: 6, riskOrder: 6, key: false,
    hint: '指数历史不足，不做推断。'
  }
};

/** 生命周期顺序：信号条与矩阵的展示顺序。 */
export const DIVERGENCE_SIGNAL_ORDER =
  ['potential', 'trend', 'caution', 'cooling', 'risk', 'cold', 'unknown'];
/** 三个关键信号：潜力 / 警惕 / 风险，在信号条与「今日重点」里强调。 */
export const DIVERGENCE_KEY_SIGNALS = ['potential', 'caution', 'risk'];

/** 相位 → 信号 key。未知/缺失返回 unknown。 */
export function phaseToSignal(phase) {
  const normalized = phase || '未知';
  const found = Object.entries(DIVERGENCE_SIGNALS)
    .find(([, meta]) => meta.phase === normalized);
  return found ? found[0] : 'unknown';
}

/** 「极高」阈值：视觉强调用，不是新状态。 */
export const DIVERGENCE_EXTREME = 90;

/**
 * 周期状态色板（明暗两套）。
 *
 * 导出是为了让测试锁住「四个视图同一状态同色」这条契约：
 * 背离视图的颜色不是另配的一套，而是从这里按相位映射过去的，
 * 所以切视图时同一个状态不会跳色。
 */
export const PHASE_PALETTE = PHASE_COLORS;

/**
 * 从周期接口数据构建背离扫描模型。
 *
 * 输入是 `/congestion/cycle` 的单个层级条目数组；输出包含每个行业的
 * 逐日信号、持续天数、新进标记，以及全市场计数与 2×3 矩阵聚合。
 * 全部是展示层派生，不进入回测。
 */
export function buildDivergenceModel(items, axisLength) {
  const rows = (items || []).map((item) => {
    const phases = toDensePhases(item.phaseSeries, axisLength);
    const congestions = toDense(item.congestionSeries, axisLength);
    // 逐日信号：相位映射 + 极热标记（仅最新一日做强调，历史格不做）。
    const signals = phases.map((phase, index) => {
      const key = phaseToSignal(phase);
      return {
        signal: key,
        phase,
        congestion: congestions[index],
        extreme: false
      };
    });
    const currentPhase = item.phase || '未知';
    const currentKey = phaseToSignal(currentPhase);
    const currentCongestion = Number(item.congestion ?? 0);
    const last = signals.length - 1;
    if (last >= 0) {
      signals[last].extreme = currentKey === 'caution'
        && currentCongestion >= DIVERGENCE_EXTREME;
    }

    // 持续天数：从末尾向前数相同相位。等于窗口长度说明窗口起点之前
    // 可能还在持续，加 `+` 后缀避免把「窗口内 30 天」误读成「总共 30 天」。
    let stateDays = 0;
    for (let index = phases.length - 1; index >= 0; index -= 1) {
      if (phases[index] === currentPhase && phases[index] !== null) stateDays += 1;
      else break;
    }
    const truncated = stateDays === phases.length && phases.length > 0;
    const isNew = phases.length >= 2
      && phases[phases.length - 1] !== null
      && phases[phases.length - 2] !== phases[phases.length - 1];

    return {
      key: item.name,
      name: item.name,
      indexCode: item.indexCode || null,
      phase: currentPhase,
      signal: currentKey,
      congestion: currentCongestion,
      return5: item.return5 ?? null,
      return20: item.return20 ?? null,
      signals,
      stateDays,
      stateDaysTruncated: truncated,
      isNew
    };
  });

  // 当日计数与 5 日前计数：unknown 单独计，不计入任何风险组。
  const counts = {};
  const previousCounts = {};
  DIVERGENCE_SIGNAL_ORDER.forEach((key) => {
    counts[key] = 0;
    previousCounts[key] = 0;
  });
  rows.forEach((row) => {
    counts[row.signal] += 1;
    const previous = row.signals[row.signals.length - 6];
    if (previous && previous.signal) previousCounts[previous.signal] += 1;
  });
  const deltas = {};
  DIVERGENCE_SIGNAL_ORDER.forEach((key) => {
    deltas[key] = counts[key] - previousCounts[key];
  });

  // 2×3 矩阵：趋势方向 × 拥挤档。极端拥挤仍归入「高」档。
  const matrix = {
    up: { low: [], mid: [], high: [] },
    down: { low: [], mid: [], high: [] }
  };
  rows.forEach((row) => {
    const trend = (row.return20 ?? null) === null
      ? null : (row.return20 > 0 ? 'up' : 'down');
    const congestion = row.congestion;
    const band = congestion >= 75 ? 'high' : congestion >= 40 ? 'mid' : 'low';
    if (trend) matrix[trend][band].push(row);
  });

  return { rows, counts, previousCounts, deltas, matrix };
}

/** 风险优先排序：风险 → 警惕 → 潜力 → 顺势 → 降温 → 冰点 → 未知。
 * 同信号内：风险/警惕拥挤度越高越靠前；潜力拥挤度越低越靠前。 */
export function divergenceSortComparator(sortKey) {
  const byName = (a, b) => a.name.localeCompare(b.name, 'zh-Hans-CN');
  const comparators = {
    risk: (a, b) => {
      const orderA = DIVERGENCE_SIGNALS[a.signal].riskOrder;
      const orderB = DIVERGENCE_SIGNALS[b.signal].riskOrder;
      if (orderA !== orderB) return orderA - orderB;
      // 风险/警惕组拥挤度越高越靠前；潜力组拥挤度越低越靠前。
      if (a.signal === 'potential' && b.signal === 'potential') {
        return a.congestion - b.congestion || byName(a, b);
      }
      return b.congestion - a.congestion || byName(a, b);
    },
    potential: (a, b) => {
      const orderA = DIVERGENCE_SIGNALS[a.signal].order;
      const orderB = DIVERGENCE_SIGNALS[b.signal].order;
      if (orderA !== orderB) return orderA - orderB;
      return a.congestion - b.congestion || byName(a, b);
    },
    congestion: (a, b) => b.congestion - a.congestion || byName(a, b),
    name: byName
  };
  return comparators[sortKey] || comparators.risk;
}


export default function SwCongestion() {
  const { theme } = useThemePreference();
  const dark = theme === 'dark';
  const [level, setLevel] = useState('1');
  const [metricKey, setMetricKey] = useState(METRICS[0].key);
  const [days, setDays] = useState(30);
  const [matrix, setMatrix] = useState(null);
  const [cycle, setCycle] = useState(null);
  const [state, setState] = useState({ loading: true, error: null });
  const [cycleGroupsOpen, setCycleGroupsOpen] = useState(!CYCLE_GROUPS_COLLAPSED_BY_DEFAULT);
  const [scrollHints, setScrollHints] = useState({ left: false, right: false });
  const [drawerSelection, setDrawerSelection] = useState(null);
  const scrollRef = useRef(null);
  const autoScrollFrameRef = useRef(null);
  const autoScrollDirectionRef = useRef(0);
  const autoScrollLastTimeRef = useRef(null);

  const load = useCallback(() => {
    setState({ loading: true, error: null });
    return typedCongestionClient.getSwCongestion({ days })
      .then((response) => {
        setMatrix(response);
        setState({ loading: false, error: null });
      })
      .catch((error) => {
        setMatrix(null);
        setState({ loading: false, error });
      });
  }, [days]);

  // 周期状态单独加载：它来自另一个接口，失败时不应该把拥挤度热力图一起拖垮。
  const loadCycle = useCallback(() => {
    return typedCongestionClient.getSwCycle({ level, days })
      .then((response) => {
        setCycle(response);
      })
      .catch(() => {
        setCycle(null);
      });
  }, [days, level]);

  useEffect(() => { load(); }, [load]);
  useEffect(() => { loadCycle(); }, [loadCycle]);

  const updateScrollHints = useCallback(() => {
    const element = scrollRef.current;
    if (!element) return;
    const maxScrollLeft = Math.max(0, element.scrollWidth - element.clientWidth);
    const next = {
      left: element.scrollLeft > 1,
      right: maxScrollLeft > 1 && element.scrollLeft < maxScrollLeft - 1
    };
    setScrollHints((previous) => (
      previous.left === next.left && previous.right === next.right ? previous : next
    ));
  }, []);

  useEffect(() => {
    const element = scrollRef.current;
    if (!element) return undefined;

    updateScrollHints();
    element.addEventListener('scroll', updateScrollHints, { passive: true });
    window.addEventListener('resize', updateScrollHints);
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(updateScrollHints);
    observer?.observe(element);
    if (element.firstElementChild) observer?.observe(element.firstElementChild);

    return () => {
      element.removeEventListener('scroll', updateScrollHints);
      window.removeEventListener('resize', updateScrollHints);
      observer?.disconnect();
    };
  }, [matrix, level, metricKey, updateScrollHints]);

  const scrollByPage = useCallback((direction) => {
    const element = scrollRef.current;
    if (!element) return;
    const distance = Math.round(element.clientWidth * 0.8);
    element.scrollBy({ left: direction * distance, behavior: 'smooth' });
  }, []);

  const stopAutoScroll = useCallback(() => {
    if (autoScrollFrameRef.current !== null) {
      cancelAnimationFrame(autoScrollFrameRef.current);
    }
    autoScrollFrameRef.current = null;
    autoScrollDirectionRef.current = 0;
    autoScrollLastTimeRef.current = null;
  }, []);

  const startAutoScroll = useCallback((direction) => {
    const element = scrollRef.current;
    if (!element) return;
    if (autoScrollFrameRef.current !== null && autoScrollDirectionRef.current === direction) return;

    stopAutoScroll();
    autoScrollDirectionRef.current = direction;

    const step = (timestamp) => {
      const current = scrollRef.current;
      if (!current || autoScrollDirectionRef.current !== direction) return;

      const previousTimestamp = autoScrollLastTimeRef.current;
      autoScrollLastTimeRef.current = timestamp;
      if (previousTimestamp === null) {
        autoScrollFrameRef.current = requestAnimationFrame(step);
        return;
      }

      const elapsed = Math.min(timestamp - previousTimestamp, AUTO_SCROLL_MAX_FRAME_MS);
      const maxScrollLeft = Math.max(0, current.scrollWidth - current.clientWidth);
      const nextScrollLeft = Math.max(
        0,
        Math.min(maxScrollLeft, current.scrollLeft + direction * AUTO_SCROLL_SPEED * elapsed / 1000)
      );

      if (Math.abs(nextScrollLeft - current.scrollLeft) < 0.01) {
        stopAutoScroll();
        return;
      }

      current.scrollLeft = nextScrollLeft;
      updateScrollHints();
      autoScrollFrameRef.current = requestAnimationFrame(step);
    };

    autoScrollFrameRef.current = requestAnimationFrame(step);
  }, [stopAutoScroll, updateScrollHints]);

  useEffect(() => () => stopAutoScroll(), [stopAutoScroll]);

  const metric = METRICS.find((item) => item.key === metricKey) || METRICS[0];
  const latestKey = LATEST_KEYS[metricKey] || LATEST_KEYS[METRICS[0].key];
  // 周期状态与背离扫描都是离散枚举，没有「当日分位」字段，
  // 走单独的数据源与上色规则。
  const isPhaseMetric = metricKey === 'phase';
  const isDivergenceMetric = metricKey === 'divergence';
  const isSignalMetric = isPhaseMetric || isDivergenceMetric;
  // 机会筛选是独立布局：左侧条件 + 右侧候选列表，不复用热力图。
  const isCandidatesMetric = metricKey === 'candidates';
  const dateAxis = matrix?.dates || [];
  const industries = useMemo(() => {
    const list = matrix?.levels?.[level] || [];
    // 当日指标高的排前面：热力图从上到下就是从最挤到最不挤。
    return [...list].sort(
      (a, b) => Number(b[latestKey] ?? 0) - Number(a[latestKey] ?? 0)
    );
  }, [matrix, level, latestKey]);

  const summary = useMemo(() => {
    // 周期状态与背离视图下没有分位字段，改用周期接口给出的合并拥挤度
    // （两个分位的均值）统计，口径与状态判定所用的拥挤度一致。
    if (isSignalMetric) {
      const items = cycle?.levels?.[level] || [];
      if (!items.length) return null;
      const values = items.map((item) => Number(item.congestion ?? 0));
      const extreme = values.filter((value) => value >= CONGESTION_THRESHOLD).length;
      const average = values.reduce((sum, value) => sum + value, 0) / values.length;
      const top = [...items].sort((a, b) => Number(b.congestion ?? 0) - Number(a.congestion ?? 0))[0];
      return { extreme, total: values.length, average, top };
    }
    if (!industries.length) return null;
    const values = industries.map((item) => Number(item[latestKey] ?? 0));
    const extreme = values.filter((value) => value >= CONGESTION_THRESHOLD).length;
    const average = values.reduce((sum, value) => sum + value, 0) / values.length;
    const top = industries[0];
    return { extreme, total: values.length, average, top };
  }, [industries, latestKey, isSignalMetric, cycle, level]);

  const denseCache = useMemo(() => {
    const map = new Map();
    industries.forEach((item) => {
      map.set(item.code, toDense(item.series?.[metricKey], dateAxis.length));
    });
    return map;
  }, [industries, metricKey, dateAxis.length]);

  // 周期状态/背离的日期轴以周期接口为准：phaseSeries 的下标是对着它生成的。
  // 两个接口的日期轴通常一致，但一旦拥挤度表刷新节奏不同，用错轴会让
  // 整行状态错位，所以这里不做假设。
  // 背离视图的日期轴同样只来自 cycle 响应，不与 /congestion 的轴拼接。
  const phaseDates = cycle?.dates || [];
  const phaseAxis = isSignalMetric && phaseDates.length ? phaseDates : dateAxis;

  // 行业名 → 当前相位。分位视图的 /congestion 响应里没有相位字段，
  // 但周期接口按行业名给的是同一套申万行业，可以直接按名对齐。
  const cyclePhaseByName = useMemo(() => {
    const map = new Map();
    (cycle?.levels?.[level] || []).forEach((item) => {
      map.set(item.name, item.phase || '未知');
    });
    return map;
  }, [cycle, level]);

  // 周期状态行：与拥挤度矩阵按行业名对齐，取回一级行业名与成分股数。
  const phaseRows = useMemo(() => {
    const items = cycle?.levels?.[level] || [];
    if (!items.length) return [];
    const metaByName = new Map(
      (matrix?.levels?.[level] || []).map((item) => [item.name, item])
    );
    const riskOrder = new Map(PHASES.map((phase, index) => [phase, index]));
    return items
      .map((item) => {
        const meta = metaByName.get(item.name);
        return {
          key: item.name,
          name: item.name,
          parent: meta?.parent || '',
          constituentCount: meta?.constituentCount ?? 0,
          phase: item.phase || '未知',
          congestion: Number(item.congestion ?? 0),
          return20: item.return20,
          // 逐日状态与逐日拥挤度都按 phaseAxis 的下标摊平。
          phases: toDensePhases(item.phaseSeries, phaseAxis.length),
          congestions: toDense(item.congestionSeries, phaseAxis.length)
        };
      })
      // 按风险排序：退潮在最上，冰点在最下。
      .sort((a, b) => (
        (riskOrder.get(a.phase) ?? 99) - (riskOrder.get(b.phase) ?? 99)
        || b.congestion - a.congestion
      ));
  }, [cycle, matrix, level, phaseAxis.length]);

  const dateLabels = useMemo(
    () => phaseAxis.map((day) => (day || '').slice(5)),
    [phaseAxis]
  );

  // 热力图轴上的最后一天 = 右侧「当日」列的那一天。
  // 点行业名进来时用它做截止日，抽屉里的数据日就和热力图最右列对得上；
  // 不传 end 让后端取「今天」会和服务端当天日期差几天（数据刷新有延迟）。
  const latestDate = phaseAxis.length ? phaseAxis[phaseAxis.length - 1] : '';

  // 背离扫描模型：信号翻译、持续天数、计数与矩阵聚合。
  // 日期轴只来自 cycle 响应（phaseAxis），与 /congestion 的轴无关。
  const divergence = useMemo(() => buildDivergenceModel(
    cycle?.levels?.[level] || [], phaseAxis.length
  ), [cycle, level, phaseAxis.length]);

  // 背离视图的排序与筛选状态。筛选是多选集合：再点一次取消单个，
  // 空集合等于不筛选。多选足够表达「看潜力+顺势」这类组合意图；
  // 矩阵格与信号条都往同一个集合里增删。
  const [divergenceSort, setDivergenceSort] = useState('risk');
  const [divergenceFilters, setDivergenceFilters] = useState(() => new Set());
  const toggleDivergenceFilter = useCallback((key) => {
    setDivergenceFilters((previous) => {
      const next = new Set(previous);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });
  }, []);
  const clearDivergenceFilters = useCallback(() => setDivergenceFilters(new Set()), []);
  // 周期状态筛选：按相位多选；空集合等于不筛选。
  // 这是一层跨视图筛选——四个视图共用同一份相位数据，
  // 所以相位筛选对所有视图都生效，而不只是周期状态视图。
  const [phaseFilters, setPhaseFilters] = useState(() => new Set());
  const togglePhaseFilter = useCallback((key) => {
    setPhaseFilters((previous) => {
      const next = new Set(previous);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });
  }, []);
  const clearPhaseFilters = useCallback(() => setPhaseFilters(new Set()), []);
  const divergenceRows = useMemo(() => {
    const filtered = divergence.rows.filter((row) => (
      (!divergenceFilters.size || divergenceFilters.has(row.signal))
      && (!phaseFilters.size || phaseFilters.has(row.phase))
    ));
    return [...filtered].sort(divergenceSortComparator(divergenceSort));
  }, [divergence, divergenceFilters, divergenceSort, phaseFilters]);

  // 分位视图筛选：按当日分位档位多选；空集合等于不筛选。
  const [quantileFilters, setQuantileFilters] = useState(() => new Set());
  const toggleQuantileFilter = useCallback((key) => {
    setQuantileFilters((previous) => {
      const next = new Set(previous);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });
  }, []);
  const clearQuantileFilters = useCallback(() => setQuantileFilters(new Set()), []);
  const quantileBandCounts = useMemo(() => {
    // 计数表的键跟着档位表走：档位从 3 档加到 6 档时，
    // 这里不用同步改 key，写死 {low,mid,high} 会漏掉新档。
    const counts = Object.fromEntries(QUANTILE_FILTER_BANDS.map((band) => [band.key, 0]));
    industries.forEach((item) => {
      const value = Number(item[latestKey] ?? 0);
      const band = QUANTILE_FILTER_BANDS.find(
        (entry) => value >= entry.min && value < entry.max
      );
      if (band) counts[band.key] += 1;
    });
    return counts;
  }, [industries, latestKey]);
  const visibleIndustries = useMemo(() => {
    return industries.filter((item) => {
      const value = Number(item[latestKey] ?? 0);
      const inQuantileBand = !quantileFilters.size
        || QUANTILE_FILTER_BANDS.some((band) => (
          quantileFilters.has(band.key) && value >= band.min && value < band.max
        ));
      // 相位筛选跨视图生效：行业名与 /congestion 矩阵按名对齐。
      const inPhase = !phaseFilters.size
        || phaseFilters.has(cyclePhaseByName.get(item.name));
      return inQuantileBand && inPhase;
    });
  }, [industries, latestKey, quantileFilters, phaseFilters, cyclePhaseByName]);

  // 周期状态按状态分组：退潮/主升在前（风险与信号最强），冰点在后。
  const cycleGroups = useMemo(() => {
    const items = cycle?.levels?.[level] || [];
    const groups = new Map(PHASES.map((phase) => [phase, []]));
    items.forEach((item) => {
      const phase = item.phase || '未知';
      if (!groups.has(phase)) groups.set(phase, []);
      groups.get(phase).push(item);
    });
    return Array.from(groups.entries())
      .filter(([, list]) => list.length > 0)
      .map(([phase, list]) => ({
        phase,
        list: [...list].sort((a, b) => Number(b.congestion ?? 0) - Number(a.congestion ?? 0))
      }));
  }, [cycle, level]);

  const cycleCounts = useMemo(() => {
    const counts = new Map(PHASES.map((phase) => [phase, 0]));
    (cycle?.levels?.[level] || []).forEach((item) => {
      const phase = item.phase || '未知';
      counts.set(phase, (counts.get(phase) || 0) + 1);
    });
    return counts;
  }, [cycle, level]);

  const visiblePhaseRows = useMemo(() => (
    phaseFilters.size
      ? phaseRows.filter((row) => phaseFilters.has(row.phase))
      : phaseRows
  ), [phaseRows, phaseFilters]);

  const levelLabel = level === '1' ? '一级行业' : '二级行业';
  const heatTitle = isDivergenceMetric
    ? `${levelLabel}趋势 × 拥挤背离热力图`
    : isPhaseMetric
      ? `${levelLabel}板块周期状态热力图`
      : `${levelLabel}拥挤度热力图`;

  // 统一筛选状态条：四个视图共用同一份文案结构，
  // 保证「筛了什么、还剩多少、怎么清掉」在任何视图下读法一致。
  const activeFilterLabels = [];
  if (phaseFilters.size) {
    activeFilterLabels.push(`相位 ${Array.from(phaseFilters).join('、')}`);
  }
  if (isDivergenceMetric && divergenceFilters.size) {
    activeFilterLabels.push(
      `信号 ${Array.from(divergenceFilters).map(divergenceLabel).join('、')}`
    );
  }
  if (!isSignalMetric && quantileFilters.size) {
    activeFilterLabels.push(
      `分位 ${QUANTILE_FILTER_BANDS
        .filter((band) => quantileFilters.has(band.key))
        // 保留完整的档位名（含区间符号）：去掉「<」「≥」会读成
        // 「拥挤 80」，让人以为阈值变了。
        .map((band) => band.label)
        .join('、')}`
    );
  }
  const currentVisibleCount = isDivergenceMetric
    ? divergenceRows.length
    : isPhaseMetric
      ? visiblePhaseRows.length
      : visibleIndustries.length;
  const currentTotalCount = isDivergenceMetric
    ? divergence.rows.length
    : isPhaseMetric
      ? phaseRows.length
      : industries.length;

  // 统一筛选状态条组件：四个视图共用，清除按钮一次清掉所有维度。
  const filterStatusChip = activeFilterLabels.length ? (
    <div className="sw-divergence-filter-chip">
      <Text type="secondary">
        {activeFilterLabels.join(' · ')}（并集）· 显示 {currentVisibleCount} / {currentTotalCount} 个行业
      </Text>
      <Button
        size="small"
        type="text"
        onClick={() => {
          clearPhaseFilters();
          clearDivergenceFilters();
          clearQuantileFilters();
        }}
      >
        清除
      </Button>
    </div>
  ) : null;

  /** 打开成分股抽屉：周期数据缺省时仍展示成分股，只是不显示状态标签。
      divergence 是背离视图附带的信号语义（标签 + 解读），抽屉只透传。
      end 是查看的截止日：点热力图某一天的格子进来是那一天，
      点左侧行业名进来不传（后端取最后一天）。 */
  const openConstituents = (name, parent, phase, divergence, end) => {
    const cycleItem = (cycle?.levels?.[level] || []).find((item) => item.name === name);
    setDrawerSelection({
      name,
      level,
      parent: parent || cycleItem?.parent || '',
      phase: phase || cycleItem?.phase || null,
      congestion: cycleItem?.congestion,
      return20: cycleItem?.return20,
      ...(end ? { end } : {}),
      ...(divergence || {})
    });
  };

  // 周期状态的图例：六种状态按风险从高到低排。
  const phaseLegend = (
    <div className="sw-congestion-legend sw-congestion-phase-legend">
      {PHASE_LEGEND.map((phase) => (
        <span key={phase} className="sw-congestion-phase-legend-item">
          <i
            className="sw-congestion-swatch"
            style={{ background: phaseColor(phase, dark) }}
          />
          {phase}
        </span>
      ))}
      {/* 「未知」用斜纹底，内联背景会覆盖斜纹，所以这里不写 background。 */}
      <span className="sw-congestion-phase-legend-item">
        <i className="sw-congestion-swatch sw-congestion-cell-unknown" />
        未知
      </span>
    </div>
  );

  // 背离视图图例：六个信号按生命周期顺序，格内是单字简称。
  const divergenceLegend = (
    <div className="sw-congestion-legend">
      {DIVERGENCE_SIGNAL_ORDER.map((key) => (
        <span key={key} className="sw-congestion-phase-legend-item">
          <i
            className="sw-congestion-swatch"
            style={{
              background: divergenceColor(key, dark, false),
              border: key === 'unknown' ? '1px dashed #8a97a6' : 'none'
            }}
          />
          {divergenceLabel(key)}
        </span>
      ))}
    </div>
  );

  // 背离信号条：与其他三个视图共用 FilterBar，
  // 段宽 = 行业占比，段内 = 名称 + 数量 + 占比，关键信号挂 5 日变化角标。
  const divergenceSignalBar = (
    <FilterBar
      label="今日信号分布"
      activeKeys={divergenceFilters}
      onToggle={toggleDivergenceFilter}
      segments={DIVERGENCE_SIGNAL_ORDER
        .filter((key) => divergence.counts[key] > 0)
        .map((key) => {
          const meta = DIVERGENCE_SIGNALS[key];
          const colors = signalColors(key);
          return {
            key,
            label: meta.label,
            count: divergence.counts[key] || 0,
            delta: DIVERGENCE_SIGNALS[key].key ? (divergence.deltas[key] || 0) : undefined,
            background: dark ? colors.darkBg : colors.bg,
            color: dark ? colors.darkFg : colors.fg
          };
        })}
    />
  );

  // 背离 2×3 矩阵：趋势方向 × 拥挤档。
  const divergenceMatrix = (
    <div className="sw-divergence-matrix" role="table" aria-label="趋势与拥挤度分布矩阵">
      <div className="sw-divergence-matrix-corner" aria-hidden="true">趋势＼拥挤</div>
      <div className="sw-divergence-matrix-head">低 &lt;40</div>
      <div className="sw-divergence-matrix-head">中 40–75</div>
      <div className="sw-divergence-matrix-head">高 ≥75</div>
      {['up', 'down'].map((trend) => (
        <React.Fragment key={trend}>
          <div className="sw-divergence-matrix-rowhead">
            {trend === 'up' ? '上行' : '下行'}
            <small>R20 {trend === 'up' ? '> 0' : '≤ 0'}</small>
          </div>
          {['low', 'mid', 'high'].map((band) => {
            const rows = divergence.matrix[trend][band];
            const signalKey = trend === 'up'
              ? (band === 'high' ? 'caution' : band === 'mid' ? 'trend' : 'potential')
              : (band === 'high' ? 'risk' : band === 'mid' ? 'cooling' : 'cold');
            const meta = DIVERGENCE_SIGNALS[signalKey];
            const top = [...rows].sort((a, b) => (
              signalKey === 'potential' || signalKey === 'cold'
                ? a.congestion - b.congestion
                : b.congestion - a.congestion
            )).slice(0, 2);
            const avgReturn = rows.length
              ? rows.reduce((sum, row) => sum + (Number(row.return20) || 0), 0) / rows.length
              : null;
            return (
              <button
                key={band}
                type="button"
                className="sw-divergence-matrix-cell"
                style={divergenceSoft(signalKey, dark)}
                aria-label={`${trend === 'up' ? '上行' : '下行'} × ${meta.label}，${rows.length} 个行业`}
                onClick={() => toggleDivergenceFilter(signalKey)}
              >
                <span className="sw-divergence-matrix-count">{rows.length}</span>
                <span className="sw-divergence-matrix-label">{meta.label}</span>
                {avgReturn !== null && (
                  <span className="sw-divergence-matrix-avg">均 {formatPercent(avgReturn)}</span>
                )}
                {top.length > 0 && (
                  <span className="sw-divergence-matrix-names">
                    {top.map((row) => row.name).join(' · ')}
                  </span>
                )}
              </button>
            );
          })}
        </React.Fragment>
      ))}
    </div>
  );

  return (
    <div className="sw-congestion-page">
      <div className="sw-congestion-header">
        <div>
          <Title level={3} style={{ margin: 0 }}>申万行业热度扫描</Title>
          <Text type="secondary">
            {matrix
              ? `数据日期 ${matrix.coverageEnd} · 近 ${dateAxis.length} 个交易日 · 覆盖自 ${matrix.coverageStart}`
              : '按成交活跃度刻画行业交易拥挤程度'}
          </Text>
        </div>
        <Space wrap>
          <Radio.Group
            aria-label="行业层级"
            role="radiogroup"
            value={level}
            className="sw-congestion-level-radio"
            onChange={(event) => setLevel(event.target.value)}
            optionType="button"
            buttonStyle="solid"
            options={[
              { value: '1', label: '申万1级' },
              { value: '2', label: '申万2级' }
            ]}
          />
          <Select
            aria-label="指标"
            value={metricKey}
            onChange={setMetricKey}
            className="sw-congestion-metric-select"
            style={{ width: 165 }}
            options={METRICS.map((item) => ({ value: item.key, label: item.label }))}
          />
          <Select
            aria-label="时间窗口"
            value={days}
            onChange={setDays}
            style={{ width: 110 }}
            options={DAY_OPTIONS.map((value) => ({ value, label: `近 ${value} 日` }))}
          />
          <Button aria-label="刷新" icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
        </Space>
      </div>

      {state.error && (
        <Alert
          type="error"
          showIcon
          message="申万行业热度扫描加载失败"
          description={errorText(state.error)}
          action={<Button aria-label="重试" onClick={load}>重试</Button>}
        />
      )}

      {!state.error && !isCandidatesMetric && summary && (
        <div className="sw-congestion-stats">
          <Card size="small">
            <Statistic
              title="最拥挤行业"
              value={summary.top?.name || '--'}
              valueStyle={{ fontSize: 18 }}
              suffix={summary.top ? (
                <Text type="secondary">
                  {isSignalMetric
                    ? `${Number(summary.top.congestion).toFixed(0)} 分位`
                    : `${Number(summary.top[latestKey]).toFixed(0)} 分位`}
                </Text>
              ) : null}
            />
          </Card>
          <Card size="small">
            <Statistic
              title={`极端拥挤行业数（≥${CONGESTION_THRESHOLD}）`}
              value={summary.extreme}
              suffix={`/ ${summary.total}`}
            />
          </Card>
          <Card size="small">
            <Statistic
              title="全市场平均拥挤度"
              value={Number(summary.average.toFixed(1))}
              suffix="分位"
            />
          </Card>
        </div>
      )}

      {/* 板块周期状态概览卡：四个视图共用同一份数据、同一种画法。
          放在筛选条上方，作为「当前市场周期分布」的公共概览；
          它与下方按视图口径的筛选条不重复——卡片是分组清单，筛选条是维度切换。 */}
      {!state.error && !isCandidatesMetric && cycle && cycleGroups.length > 0 && (
        <Card
          className="sw-congestion-cycle-card"
          title="板块周期状态"
          extra={
            <button
              type="button"
              className="sw-congestion-cycle-toggle"
              aria-expanded={cycleGroupsOpen}
              onClick={() => setCycleGroupsOpen((open) => !open)}
            >
              {cycleGroupsOpen ? '收起' : '展开'}
              <DownOutlined
                className={`sw-congestion-cycle-toggle-arrow${cycleGroupsOpen ? ' is-open' : ''}`}
                aria-hidden="true"
              />
            </button>
          }
        >
          <div className="sw-congestion-cycle-summary">
            {PHASES.map((phase) => (
              <button
                key={phase}
                type="button"
                className={`sw-congestion-cycle-chip${phaseFilters.has(phase) ? ' is-active' : ''}`}
                aria-pressed={phaseFilters.has(phase)}
                aria-label={`${phase} ${cycleCounts.get(phase) || 0} 个行业`}
                title={`${phase} · ${cycleCounts.get(phase) || 0} 个 · 点击筛选（可多选）`}
                onClick={() => togglePhaseFilter(phase)}
              >
                <i
                  className="sw-congestion-cycle-dot"
                  style={{ background: dark ? PHASE_COLORS[phase]?.darkBg : PHASE_COLORS[phase]?.bg }}
                />
                {phase}
                <b>{cycleCounts.get(phase) || 0}</b>
              </button>
            ))}
          </div>
          {cycleGroupsOpen && (
            <div className="sw-congestion-cycle-groups">
              {cycleGroups.map((group) => (
                <div key={group.phase} className="sw-congestion-cycle-group">
                  <div className="sw-congestion-cycle-group-head">
                    <span
                      className="sw-congestion-cycle-tag"
                      style={{
                        background: dark ? PHASE_COLORS[group.phase]?.darkBg : PHASE_COLORS[group.phase]?.bg,
                        color: dark ? PHASE_COLORS[group.phase]?.darkFg : PHASE_COLORS[group.phase]?.fg
                      }}
                    >
                      {group.phase}
                    </span>
                    <Text type="secondary">{group.list.length} 个行业</Text>
                  </div>
                  <div className="sw-congestion-cycle-list">
                    {group.list.map((item) => (
                      <Tooltip
                        key={item.name}
                        title={`${item.name} · 拥挤度 ${Number(item.congestion).toFixed(1)} 分位 · 20 日 ${formatPercent(item.return20)}`}
                      >
                        <span className="sw-congestion-cycle-item">
                          <span className="sw-congestion-cycle-name">{item.name}</span>
                          <span className="sw-congestion-cycle-bar">
                            <i
                              style={{
                                width: `${Math.max(4, Math.min(100, Number(item.congestion) || 0))}%`
                              }}
                            />
                          </span>
                          <span className="sw-congestion-cycle-value">{Number(item.congestion).toFixed(0)}</span>
                          <span
                            className={`sw-congestion-cycle-return ${Number(item.return20) > 0 ? 'is-up' : Number(item.return20) < 0 ? 'is-down' : ''}`}
                          >
                            {formatPercent(item.return20)}
                          </span>
                        </span>
                      </Tooltip>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          )}
          <div className="sw-congestion-note">
            口径：拥挤度 = 等权换手率分位与成交额占比分位的均值；方向 = 申万指数 20 个交易日涨跌幅。
            状态 = 拥挤度档（高 ≥75 / 中 40–75 / 低 &lt;40）× 方向（涨 / 跌）。
            「未知」表示该行业缺少足够的指数行情历史，不做推测。
          </div>
        </Card>
      )}

      {/* 背离视图：热力图上方放信号条（比例 + 5 日变化），下方放矩阵与今日重点。
          信号条与矩阵格点击即筛选，多选取并集；unknown 不计入任何风险组。 */}
      {!state.error && isDivergenceMetric && divergence.rows.length > 0 && (
        <>
          {divergenceSignalBar}
          {activeFilterLabels.length > 0 && filterStatusChip}
        </>
      )}

      {/* 分位视图筛选条：按当日分位档位多选，口径与统计卡一致（≥80 极端拥挤）。 */}
      {!state.error && !isSignalMetric && !isCandidatesMetric && industries.length > 0 && (
        <>
          <FilterBar
            label="分位档位筛选"
            activeKeys={quantileFilters}
            onToggle={toggleQuantileFilter}
            segments={QUANTILE_FILTER_BANDS.map((band, index) => ({
              key: band.key,
              label: band.label,
              count: quantileBandCounts[band.key],
              // 段底色取自热力图同一张色板：筛选条与格子同色同档。
              background: heatBandColor(index, dark),
              color: heatBandTextColor(index, dark)
            }))}
          />
          {activeFilterLabels.length > 0 && filterStatusChip}
        </>
      )}

      {/* 周期状态筛选条：按相位多选，颜色沿用周期色板。 */}
      {!state.error && isPhaseMetric && phaseRows.length > 0 && (
        <>
          <FilterBar
            label="周期状态筛选"
            activeKeys={phaseFilters}
            onToggle={togglePhaseFilter}
            segments={[
              ...PHASE_LEGEND.map((phase) => ({
                key: phase,
                label: phase,
                count: cycleCounts.get(phase) || 0,
                background: phaseColor(phase, dark),
                color: phaseTextColor(phase, dark)
              })),
              {
                key: '未知',
                label: '未知',
                count: cycleCounts.get('未知') || 0,
                // 留空让 CSS 类的斜纹与底色自己生效：与热力图里的「未知」格同一种画法。
                background: undefined,
                color: '#8a97a6',
                striped: true
              }
            ].filter((segment) => segment.count > 0)}
          />
          {activeFilterLabels.length > 0 && filterStatusChip}
        </>
      )}

      {!state.error && !isCandidatesMetric && (
        <Card
          className="sw-congestion-heat-card"
          title={heatTitle}
          extra={
            <div className="sw-congestion-card-extra">
              <Text type="secondary" className="sw-congestion-click-hint">点击行业名查看成分股</Text>
              {isDivergenceMetric ? divergenceLegend : isPhaseMetric ? phaseLegend : (
                <div className="sw-congestion-legend">
                  <Text type="secondary">低</Text>
                  {/* 图例色块直接取分位档色板：图例六色 = 筛选条六档 = 热力图六色。 */}
                  {HEAT_PALETTES[dark ? 'dark' : 'light'].map((color, index) => (
                    <i
                      key={color}
                      className="sw-congestion-swatch"
                      style={{ background: color }}
                    />
                  ))}
                  <Text type="secondary">高</Text>
                </div>
              )}
            </div>
          }
        >
          {state.loading && !matrix && <div aria-live="polite">加载中...</div>}
          {!state.loading && isSignalMetric && !phaseRows.length && (
            <Empty description={isDivergenceMetric ? '暂无背离数据' : '暂无周期状态数据'} />
          )}
          {!state.loading && !isSignalMetric && !industries.length && (
            <Empty description="暂无拥挤度数据" />
          )}
          {Boolean(matrix) && (isSignalMetric ? phaseRows.length > 0 : industries.length > 0) && (
            <div className="sw-congestion-heat-viewport">
              {scrollHints.left && (
                <button
                  type="button"
                  className="sw-congestion-scroll-hint sw-congestion-scroll-hint-left"
                  aria-label="向左滚动"
                  title="悬停向左滚动"
                  onMouseEnter={() => startAutoScroll(-1)}
                  onMouseLeave={stopAutoScroll}
                  onFocus={() => startAutoScroll(-1)}
                  onBlur={stopAutoScroll}
                  onClick={() => scrollByPage(-1)}
                >
                  <LeftOutlined aria-hidden="true" />
                </button>
              )}
              <div className="sw-congestion-heat-scroll" ref={scrollRef}>
                <div
                  className="sw-congestion-heat-grid"
                  style={{ '--sw-congestion-days': phaseAxis.length }}
                >
                  <div className="sw-congestion-row sw-congestion-header-row">
                    <div className="sw-congestion-name-cell">行业</div>
                    <div className="sw-congestion-cells sw-congestion-date-head">
                      {dateLabels.map((label, index) => (
                        <span key={index} className="sw-congestion-date-label">{label}</span>
                      ))}
                    </div>
                    <div className="sw-congestion-latest-cell">当日</div>
                  </div>
                  {isDivergenceMetric
                    ? divergenceRows.map((row) => {
                      const hint = DIVERGENCE_SIGNALS[row.signal].hint;
                      const extreme = row.signal === 'caution' && row.congestion >= DIVERGENCE_EXTREME;
                      const daysLabel = `${row.stateDays}${row.stateDaysTruncated ? '+' : ''}d`;
                      return (
                        <div className="sw-congestion-row" key={row.key}>
                          <Tooltip title={`${row.name} · ${hint} · 拥挤度 ${row.congestion.toFixed(1)} 分位 · 20 日 ${formatPercent(row.return20)}`}>
                            <button
                              type="button"
                              className="sw-congestion-name-cell sw-congestion-name-button"
                              aria-label={`查看${row.name}成分股`}
                              onClick={() => openConstituents(row.name, '', row.phase, {
                                divergenceLabel: `${divergenceLabel(row.signal)}（${row.phase}）`,
                                divergenceHint: DIVERGENCE_SIGNALS[row.signal].hint
                              }, latestDate)}
                            >
                              <span className="sw-congestion-name-text">{row.name}</span>
                              {row.isNew && <span className="sw-divergence-new-badge" title="今日新进">新</span>}
                              {level === '2' && row.indexCode ? (
                                <span className="sw-congestion-parent">{row.indexCode}</span>
                              ) : null}
                            </button>
                          </Tooltip>
                          <div className="sw-congestion-cells">
                            {row.signals.map((point, index) => {
                              const isUnknown = point.signal === 'unknown';
                              const cellExtreme = index === row.signals.length - 1 && point.extreme;
                              const cellText = divergenceTextColor(point.signal, dark, cellExtreme);
                              return (
                                <span
                                  key={index}
                                  className={`sw-congestion-cell sw-congestion-cell-phase sw-congestion-cell-clickable${
                                    isUnknown ? ' sw-congestion-cell-unknown' : ''
                                  }${index === row.signals.length - 1 ? ' sw-divergence-cell-today' : ''}`}
                                  title={`${row.name} · ${phaseAxis[index] || ''} · ${divergenceLabel(point.signal)}（${point.phase || '--'}）· 拥挤度 ${point.congestion === null || point.congestion === undefined ? '--' : Number(point.congestion).toFixed(1)}`}
                                  role="button"
                                  tabIndex={0}
                                  aria-label={`查看${row.name} ${phaseAxis[index] || ''} 成分股`}
                                  onClick={() => openConstituents(row.name, '', row.phase, {
                                    divergenceLabel: `${divergenceLabel(point.signal)}（${point.phase}）`,
                                    divergenceHint: DIVERGENCE_SIGNALS[point.signal].hint
                                  }, phaseAxis[index])}
                                  onKeyDown={(event) => {
                                    if (event.key !== 'Enter' && event.key !== ' ') return;
                                    event.preventDefault();
                                    openConstituents(row.name, '', row.phase, {
                                      divergenceLabel: `${divergenceLabel(point.signal)}（${point.phase}）`,
                                      divergenceHint: DIVERGENCE_SIGNALS[point.signal].hint
                                    }, phaseAxis[index]);
                                  }}
                                  style={{
                                    backgroundColor: isUnknown ? undefined : divergenceColor(point.signal, dark, cellExtreme),
                                    color: isUnknown ? undefined : cellText
                                  }}
                                >
                                  {point.signal === 'unknown' ? '?' : divergenceMark(point.signal)}
                                </span>
                              );
                            })}
                          </div>
                          <div
                            className="sw-congestion-latest-cell sw-divergence-latest"
                            style={{ color: divergenceTextColor(row.signal, dark, extreme), background: divergenceColor(row.signal, dark, extreme) }}
                            title={`${divergenceLabel(row.signal)}（${row.phase}）· 持续 ${daysLabel}`}
                          >
                            {divergenceMark(row.signal)}
                            <span className="sw-divergence-latest-days">{daysLabel}</span>
                          </div>
                        </div>
                      );
                    })
                    : isPhaseMetric
                    ? visiblePhaseRows.map((row) => (
                      <div className="sw-congestion-row" key={row.key}>
                        <Tooltip title={`${row.name} · ${row.parent || '一级行业'} · ${row.constituentCount} 只成分股 · 拥挤度 ${row.congestion.toFixed(1)} 分位 · 20 日 ${formatPercent(row.return20)} · 点击查看成分股`}>
                          <button
                            type="button"
                            className="sw-congestion-name-cell sw-congestion-name-button"
                            aria-label={`查看${row.name}成分股`}
                            onClick={() => openConstituents(row.name, row.parent, row.phase, null, latestDate)}
                          >
                            <span className="sw-congestion-name-text">{row.name}</span>
                            {level === '2' && row.parent ? (
                              <span className="sw-congestion-parent">{row.parent}</span>
                            ) : null}
                          </button>
                        </Tooltip>
                        <div className="sw-congestion-cells">
                          {row.phases.map((phase, index) => (
                            <span
                              key={index}
                                className={`sw-congestion-cell sw-congestion-cell-phase sw-congestion-cell-clickable${
                                phase === '未知' ? ' sw-congestion-cell-unknown' : ''
                              }`}
                              title={`${row.name} · ${phaseAxis[index]} · ${phase || '--'} · 拥挤度 ${row.congestions[index] === null || row.congestions[index] === undefined ? '--' : Number(row.congestions[index]).toFixed(1)}`}
                                role="button"
                                tabIndex={0}
                                aria-label={`查看${row.name} ${phaseAxis[index]} 成分股`}
                                onClick={() => openConstituents(row.name, row.parent, row.phase, null, phaseAxis[index])}
                                onKeyDown={(event) => {
                                  if (event.key !== 'Enter' && event.key !== ' ') return;
                                  event.preventDefault();
                                  openConstituents(row.name, row.parent, row.phase, null, phaseAxis[index]);
                                }}
                              style={{
                                // 用 backgroundColor 而不是 background 简写：
                                // 简写会把 CSS 类里的斜纹 background-image 一起清掉。
                                backgroundColor: phase && phase !== '未知' ? phaseColor(phase, dark) : undefined,
                                color: phase && phase !== '未知' ? phaseTextColor(phase, dark) : undefined
                              }}
                            >
                              {phase ? phaseMark(phase) : ''}
                            </span>
                          ))}
                        </div>
                        <div
                          className="sw-congestion-latest-cell"
                          style={{ color: phaseTextColor(row.phase, dark), background: phaseColor(row.phase, dark) }}
                        >
                          {phaseMark(row.phase)}
                        </div>
                      </div>
                    ))
                    : visibleIndustries.map((item) => {
                      const series = denseCache.get(item.code) || [];
                      const latest = Number(item[latestKey] ?? 0);
                      return (
                        <div className="sw-congestion-row" key={item.code}>
                          <Tooltip title={`${item.name} · ${item.parent || '一级行业'} · ${item.constituentCount} 只成分股 · 点击查看成分股`}>
                            <button
                              type="button"
                              className="sw-congestion-name-cell sw-congestion-name-button"
                              aria-label={`查看${item.name}成分股`}
                            onClick={() => openConstituents(item.name, item.parent, null, null, latestDate)}
                            >
                              <span className="sw-congestion-name-text">{item.name}</span>
                              {level === '2' && item.parent ? (
                                <span className="sw-congestion-parent">{item.parent}</span>
                              ) : null}
                            </button>
                          </Tooltip>
                          <div className="sw-congestion-cells">
                            {series.map((value, index) => (
                              <span
                                key={index}
                                className="sw-congestion-cell sw-congestion-cell-clickable"
                                title={`${item.name} · ${dateAxis[index]} · ${metric.label} ${value === null ? '--' : Number(value).toFixed(1)}`}
                                role="button"
                                tabIndex={0}
                                aria-label={`查看${item.name} ${dateAxis[index]} 成分股`}
                                onClick={() => openConstituents(item.name, item.parent, null, null, dateAxis[index])}
                                onKeyDown={(event) => {
                                  if (event.key !== 'Enter' && event.key !== ' ') return;
                                  event.preventDefault();
                                  openConstituents(item.name, item.parent, null, null, dateAxis[index]);
                                }}
                                style={{
                                  background: value === null ? 'transparent' : heatColor(value, dark),
                                  color: value === null ? 'transparent' : heatTextColor(value, dark)
                                }}
                              >
                                {value === null ? '' : Math.round(value)}
                              </span>
                            ))}
                          </div>
                          <div
                            className="sw-congestion-latest-cell"
                            style={{ color: heatTextColor(latest, dark), background: heatColor(latest, dark) }}
                          >
                            {Math.round(latest)}
                          </div>
                        </div>
                      );
                    })}
                </div>
              </div>
              {scrollHints.right && (
                <button
                  type="button"
                  className="sw-congestion-scroll-hint sw-congestion-scroll-hint-right"
                  aria-label="向右滚动"
                  title="悬停向右滚动"
                  onMouseEnter={() => startAutoScroll(1)}
                  onMouseLeave={stopAutoScroll}
                  onFocus={() => startAutoScroll(1)}
                  onBlur={stopAutoScroll}
                  onClick={() => scrollByPage(1)}
                >
                  <RightOutlined aria-hidden="true" />
                </button>
              )}
            </div>
          )}
          <div className="sw-congestion-note">
            {isDivergenceMetric ? (
              <>
                口径：信号 = 周期状态的决策语言（预热→潜力、启动→顺势、主升→警惕、降温→降温、退潮→风险、冰点→冰点）；
                阈值沿用周期口径（高 ≥75 / 中 40–75 / 低 &lt;40），拥挤度 ≥90 在「警惕」内做深色强调，不新增状态。
                信号是赔率与风险提示，不是交易指令；历史分位含未来数据，仅最新一日无前视。
              </>
            ) : isPhaseMetric ? (
              <>
                口径：状态 = 拥挤度档（高 ≥75 / 中 40–75 / 低 &lt;40）× 价格方向（申万指数 20 个交易日涨跌）。
                格内为状态简称：升 = 主升、启 = 启动、预 = 预热、降 = 降温、退 = 退潮、冰 = 冰点。
                「未知」表示缺少足够的指数行情历史，不做推测；空白格表示当日没有拥挤度数据。
              </>
            ) : (
              <>
                口径：指标1 = 成分股换手率算术平均（等权）的历史分位；指标2 = 行业成交额 ÷ 全市场成交额的历史分位。
                分位区间 0–100，2010-01-01 起算；分位 ≥ {CONGESTION_THRESHOLD} 视为极端拥挤。
                成分股取当前快照，回溯历史含前视偏差。
              </>
            )}
          </div>
        </Card>
      )}
      {/* 背离视图：2×3 矩阵 + 今日重点。矩阵格子点击=筛选；榜单默认风险 Tab。 */}
      {!state.error && isDivergenceMetric && divergence.rows.length > 0 && (
        <div className="sw-divergence-lower">
          <Card size="small" title="趋势 × 拥挤度分布" className="sw-divergence-matrix-card">
            {divergenceMatrix}
            <div className="sw-congestion-note">
              从左上到右下是拥挤交易的完整生命周期：潜力 → 顺势 → 警惕 → 降温 → 风险。
              背景深浅 = 该格行业数量占比，不是收益高低。
            </div>
          </Card>
          <Card size="small" title="今日重点" className="sw-divergence-focus-card">
            {DIVERGENCE_KEY_SIGNALS.map((key) => {
              const rows = [...divergence.rows]
                .filter((row) => row.signal === key)
                .sort((a, b) => (
                  key === 'potential' ? a.congestion - b.congestion : b.congestion - a.congestion
                ));
              return (
                <div key={key} className="sw-divergence-focus-group">
                  <div className="sw-divergence-focus-head">
                    <span
                      className="sw-divergence-focus-tag"
                      style={divergenceSoft(key, dark)}
                    >
                      {divergenceLabel(key)} {rows.length}
                    </span>
                  </div>
                  {rows.length === 0 && (
                    <Text type="secondary" className="sw-divergence-focus-empty">暂无</Text>
                  )}
                  {rows.map((row, index) => (
                    <button
                      key={row.key}
                      type="button"
                      className="sw-divergence-focus-row"
                      aria-label={`今日重点：查看${row.name}成分股`}
                      onClick={() => openConstituents(row.name, '', null, null, latestDate)}
                    >
                      <span className="sw-divergence-focus-rank">{index + 1}</span>
                      <span className="sw-divergence-focus-name">{row.name}</span>
                      <span className={`sw-divergence-focus-return ${Number(row.return20) > 0 ? 'is-up' : Number(row.return20) < 0 ? 'is-down' : ''}`}>
                        {formatPercent(row.return20)}
                      </span>
                      <span className="sw-divergence-focus-congestion">
                        <i style={{ width: `${Math.max(4, Math.min(100, row.congestion))}%` }} />
                      </span>
                      <span className="sw-divergence-focus-value">{row.congestion.toFixed(0)}</span>
                      <span className="sw-divergence-focus-days">
                        {row.stateDays}{row.stateDaysTruncated ? '+' : ''}d
                      </span>
                      {/* 徽标槽固定占位，避免有「新」的行把右侧数值列挤歪。 */}
                      <span className="sw-divergence-focus-flag">
                        {row.isNew && <span className="sw-divergence-new-badge" title="今日新进">新</span>}
                      </span>
                    </button>
                  ))}
                </div>
              );
            })}
            <div className="sw-congestion-note">
              风险/警惕按拥挤度从高到低；潜力按拥挤度从低到高。信号是风险暴露提示，不是交易指令。
            </div>
          </Card>
        </div>
      )}
      {!state.error && isCandidatesMetric && (
        <SwCandidatesPanel
          level={level}
          dark={dark}
          onOpenIndustry={(industry, asOf) => openConstituents(industry, '', null, null, asOf)}
        />
      )}
      <SwConstituentsDrawer
        open={Boolean(drawerSelection)}
        selection={drawerSelection}
        onClose={() => setDrawerSelection(null)}
      />
    </div>
  );
}
