import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Card, Empty, InputNumber, Modal, Select, Space, Tabs, Tag, Tooltip, Typography, message, theme } from 'antd';
import Table from '../components/SkeletonTable';
import { Table as AntTable } from 'antd';
import SimulatorTimeline from '../components/SimulatorTimeline';
import SimulatorComparison, { buildComparison } from '../components/SimulatorComparison';
import SimulatorHistoryReturns from '../components/SimulatorHistoryReturns';
import './simulatorTimeline.css';
import { ArrowLeftOutlined, PlayCircleOutlined, PauseCircleOutlined, PlusOutlined, ReloadOutlined, StepForwardOutlined, StopOutlined } from '@ant-design/icons';
import ReactECharts from 'echarts-for-react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { typedBacktestClient, typedSimulatorClient } from '../services/typedHelixApi';
import {
  ANNUALIZATION_MIN_DAYS,
  buildBenchmarkEquity,
  buildBenchmarkSeries,
  computeBenchmarkReturn,
  computeExcessReturn,
  computeIntervalMetrics,
  mergeBacktestAndSimEquity,
  resolveChartSeriesVisibility,
  resolveDisplayedAdvance,
  resolveAnnualizedMetrics,
  selectLatestAdvanceForDate,
  sortSessionsByPnl
} from './simulatorMetrics';

const { Title, Text, Paragraph } = Typography;
export const SIM_AGREEMENT_VERSION = 'sim-agreement-v1';

const STATUS_COLOR = {
  CREATED: 'default',
  RUNNING: 'processing',
  PAUSED: 'warning',
  STOPPED: 'error',
  QUEUED: 'default',
  SUCCEEDED: 'success',
  FAILED: 'error',
  CANCELLED: 'default'
};

const ORDER_REJECTED_PREFIX = '[ORDER_REJECTED]';

const STATUS_LABEL = {
  CREATED: '已创建',
  RUNNING: '运行中',
  PAUSED: '已暂停',
  STOPPED: '已停止',
  QUEUED: '排队中',
  SUCCEEDED: '成功',
  FAILED: '失败',
  CANCELLED: '已取消'
};

const ADVANCE_ERROR_HINT = {
  DATASET_NOT_READY: '目标交易日行情未就绪，请补齐数据后重新推进',
  GATEWAY_SUBMIT_FAILED: '执行网关提交失败，请稍后重试',
  ADVANCE_IN_FLIGHT: '该日推进仍在进行中',
  SIM_DAY_ADVANCE_FAILED: '日推进失败',
  AUXILIARY_DATA_UNAVAILABLE: '辅助数据不可用，请检查数据版本',
  SIM_INPUT_MISMATCH: '执行输入与冻结契约不一致，请检查策略参数和数据版本',
  STRATEGY_STATE_UNDECLARED: '请从新版策略新建会话重跑',
  STRATEGY_STATE_MISMATCH: '策略状态与冻结声明不一致，请检查持仓台账'
};

export function statusLabel(value) {
  if (!value) return '—';
  return STATUS_LABEL[value] || value;
}

function money(value) {
  if (value == null || value === '') return '--';
  const number = Number(value);
  if (!Number.isFinite(number)) return String(value);
  return number.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function moneyDelta(value) {
  if (value == null || value === '') return null;
  const number = Number(value);
  if (!Number.isFinite(number)) return null;
  const abs = Math.abs(number).toLocaleString('zh-CN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
  });
  if (number > 0) return `+${abs}`;
  if (number < 0) return `-${abs}`;
  return abs;
}

/**
 * 「盈亏」列的下一次排序方向。
 *
 * <p>首次点击从升序开始（亏得最少的排最前，符合「先看最惨的」直觉），
 * 之后在升序/降序之间来回切换；不做「取消排序」态——一列可排序的表，
 * 让用户能一直切方向比让他先取消再重排更顺手。</p>
 *
 * @param {'ascend'|'descend'|null} current 当前方向
 * @returns {'ascend'|'descend'} 下一次方向
 */
function nextPnlSortOrder(current) {
  return current === 'ascend' ? 'descend' : 'ascend';
}

/** 后端按真实交易日历计算的下一交易日（已含法定节假日），直接采用，前端不再按工作日推算。 */
export function resolveNextTradeDate(session) {
  if (!session) return null;
  return session.nextTradeDate || null;
}

/**
 * 可推进到的最晚交易日（用于「推进到最新」文案）。
 *
 * 优先用会话响应里的 latestCompleteTradingDate —— 它是该数据集**最新就绪版本**的完整
 * 交易日，与后端推进时的实际口径一致。dataset.latestCompleteTradingDate 是会话创建
 * 时冻结版本的快照值，数据发布后就会落后，用它估算会少算可推进的天数。
 */
function resolveLatestComplete(session) {
  const dataset = session?.dataset || {};
  return session?.latestCompleteTradingDate
    || dataset.latestCompleteTradingDate
    || dataset.coverageEnd
    || null;
}

function advanceErrorHint(errorCode) {
  if (!errorCode) return '';
  return ADVANCE_ERROR_HINT[errorCode] || errorCode;
}

function nextTradeDateStatusLabel(status) {
  switch (status) {
    case 'WAITING_FOR_DATA': return '等待数据发布';
    case 'CAUGHT_UP': return '已推进到最新';
    case 'CALENDAR_UNAVAILABLE': return '交易日历暂不可用';
    case 'OUT_OF_COVERAGE': return '超出日历覆盖范围';
    case 'PROJECTED': return '日历尚未确认该日';
    case 'NO_OPEN_DAY': return '未找到可用开市日';
    default: return status || '';
  }
}

function advanceErrorText(advance) {
  const detail = advance?.resultSummary?.errorMessage || advance?.errorMessage || '';
  const hint = advanceErrorHint(advance?.errorCode);
  if (advance?.errorCode === 'STRATEGY_STATE_UNDECLARED') {
    return detail ? `${hint}：${detail}` : hint;
  }
  return detail || hint || advance?.errorCode || '';
}

function dayKey(value) {
  if (!value) return '';
  return String(value).slice(0, 10);
}

function backtestLabel(run) {
  const snapshot = run?.requestSnapshot || {};
  const name = snapshot.strategyName || run?.strategyName || '未命名策略';
  const range = snapshot.dateRange || {};
  const dates = range.start && range.end ? `${range.start} ~ ${range.end}` : '日期未知';
  return `${name} · ${run.runId} · ${dates}`;
}

function formatDateRange(range) {
  if (range.start && range.end) return `${range.start} ~ ${range.end}`;
  return '';
}

/** Dedupe auto-create when React Strict Mode remounts the effect. */
const autoCreateInflight = new Map();

function createSessionOnce(sourceBacktestRunId, initialCapital) {
  const key = `${sourceBacktestRunId}:${initialCapital ?? ''}`;
  let pending = autoCreateInflight.get(key);
  if (!pending) {
    pending = typedSimulatorClient.createSession({
      sourceBacktestRunId,
      agreementVersion: SIM_AGREEMENT_VERSION,
      ...(initialCapital ? { initialCapital } : {})
    }).finally(() => {
      autoCreateInflight.delete(key);
    });
    autoCreateInflight.set(key, pending);
  }
  return pending;
}

function StatusTag({ status }) {
  return <Tag color={STATUS_COLOR[status] || 'default'}>{statusLabel(status)}</Tag>;
}

/** 把小数比率格式化为带符号百分比；缺失时返回 '--'。 */
function moneyPercent(rate, { signed = false } = {}) {
  if (rate == null || rate === '') return '--';
  const number = Number(rate);
  if (!Number.isFinite(number)) return '--';
  const sign = signed && number > 0 ? '+' : '';
  return `${sign}${(number * 100).toFixed(2)}%`;
}

/**
 * 按盈亏正负返回方向语义色。
 *
 * <p>与全站 A2 决策一致：红涨绿跌。此前这里用 antd 的 success/danger（正=绿、负=红），
 * 与页面其余部分的红涨绿跌冲突。</p>
 */
/**
 * 读取净值曲线颜色令牌。
 *
 * <p>echarts 画在 canvas 上，读不到 CSS 变量，所以从 theme/tokens.css 的
 * --hx-chart-equity 取计算值，保证令牌是唯一来源（与 Dashboard 的 chartPalette 同思路）。</p>
 */
function chartBrandColor() {
  if (typeof window === 'undefined') return '#0A804F';
  const value = window.getComputedStyle(document.documentElement)
    .getPropertyValue('--hx-brand')
    .trim();
  return value || '#0A804F';
}

function chartSurfaceColor() {
  if (typeof window === 'undefined') return '#FFFFFF';
  const value = window.getComputedStyle(document.documentElement)
    .getPropertyValue('--hx-surface')
    .trim();
  return value || '#FFFFFF';
}

function chartEquityColor() {
  if (typeof window === 'undefined') return '#1677ff';
  const value = window.getComputedStyle(document.documentElement)
    .getPropertyValue('--hx-chart-equity')
    .trim();
  return value || '#1677ff';
}

/**
 * 拉取会话的全部推进记录。
 *
 * <p>后端按页返回，这里循环翻完所有页：页面上已经没有单独的推进历史列表，
 * 悬停浮层与失败排查都要用到完整记录，只取第一页会让早期日期查不到。</p>
 *
 * @param {string} sessionId 会话 id
 * @param {number} pageSize 每页条数
 * @returns {Promise<{items: Array, page: number, hasNext: boolean}>}
 */
export async function loadAllAdvances(sessionId, pageSize = 200) {
  const items = [];
  let page = 1;
  let hasNext = true;
  // 上限保护：避免后端分页异常时无限翻页。
  while (hasNext && page <= 50) {
    const next = await typedSimulatorClient.listAdvances(sessionId, page, pageSize);
    items.push(...(next?.items || []));
    hasNext = Boolean(next?.hasNext);
    page += 1;
  }
  return { items, page: page - 1, hasNext };
}

export function resolvePendingAdvanceRange(days) {
  const pending = (days || [])
    .filter((day) => day && day.state === 'future' && day.date)
    .map((day) => String(day.date));
  if (!pending.length) return null;
  return { start: pending[0], end: pending[pending.length - 1], days: pending.length };
}

/**
 * 时间轴起点：模拟开始日再往前留一段历史。
 *
 * <p>会话只从 startDate 开始推进，之前是源回测的历史区间。把起点定在 asofDate
 * 会让更早的日期完全不在响应里，用户向左滑动只能看到空白。这里从 startDate
 * 往前多取一段（上限由后端 120 天窗口与分段拉取共同兜住），让历史可被滑到。</p>
 *
 * @param {object} session 会话
 * @returns {string|undefined} 起始自然日（含）
 */
export function resolveTimelineStart(session) {
  const anchor = session?.asofDate || session?.startDate;
  if (!anchor) return undefined;
  const startMs = Date.parse(`${anchor}T00:00:00Z`);
  if (!Number.isFinite(startMs)) return anchor;
  const historyDays = 60;
  const start = new Date(startMs - historyDays * 24 * 60 * 60 * 1000);
  return start.toISOString().slice(0, 10);
}

/**
 * 分段拉取交易日轴，覆盖「已推进末日 → 数据集就绪日」的完整区间。
 *
 * <p>后端 /timeline 单次请求最多返回 120 个自然日，而待推进区间可能跨两百多个自然日，
 * 直接请求只会拿到最后 120 天，区间天数会被少算一半。这里按 119 天切片依次请求再拼接，
 * 每段都落在后端允许的窗口内，不需要改后端契约。</p>
 *
 * @param {string} sessionId 会话 id
 * @param {string} [from] 起始交易日（含）
 * @param {string} [to] 结束交易日（含）
 * @returns {Promise<object|null>} 合并后的时间轴；日历不可用时返回 null
 */
export async function loadTimelineRange(sessionId, from, to) {
  if (!from || !to) {
    return typedSimulatorClient.getTimeline(sessionId).catch(() => null);
  }
  const startMs = Date.parse(`${from}T00:00:00Z`);
  const endMs = Date.parse(`${to}T00:00:00Z`);
  if (!Number.isFinite(startMs) || !Number.isFinite(endMs) || endMs < startMs) {
    return typedSimulatorClient.getTimeline(sessionId).catch(() => null);
  }
  // 后端上限 120 个自然日，留 1 天余量避免边界被裁掉一天。
  const CHUNK_MS = 119 * 24 * 60 * 60 * 1000;
  const pages = [];
  for (let cursor = startMs; cursor <= endMs; cursor += CHUNK_MS) {
    const chunkEnd = Math.min(cursor + CHUNK_MS, endMs);
    pages.push(typedSimulatorClient.getTimeline(
      sessionId,
      new Date(cursor).toISOString().slice(0, 10),
      new Date(chunkEnd).toISOString().slice(0, 10)
    ).catch(() => null));
  }
  const usable = (await Promise.all(pages)).filter(Boolean);
  if (!usable.length) return null;
  const days = [];
  const seen = new Set();
  for (const page of usable) {
    for (const day of page.days || []) {
      const key = day?.date;
      if (!key || seen.has(key)) continue;
      seen.add(key);
      days.push(day);
    }
  }
  days.sort((left, right) => String(left.date).localeCompare(String(right.date)));
  return { ...usable[0], from, to, days };
}

/**
 * 生成权益曲线悬停浮层的内容。
 *
 * <p>推进历史原来是一列纵向 Timeline，占掉整屏高度却只承载「日期 + 状态 + 成交笔数」。
 * 这些信息本来就是曲线某一天的属性，因此改为在曲线上悬停时用浮层给出：
 * 同一天的信息不需要另开一处列表，也不会把人推离曲线。</p>
 *
 * @param {Array<{axisValue: number, seriesName?: string, value: number[]}>} params ECharts 悬停参数
 * @param {Map<string, object>} advanceByDate 交易日 → 推进记录
 * @param {Map<string, object>} equityByDate 交易日 → 净值点
 * @returns {string} 浮层 HTML
 */
export function buildEquityTooltip(params, advanceByDate, equityByDate) {
  const first = (params || [])[0];
  if (!first) return '';
  const timestamp = Number(first.axisValue);
  if (!Number.isFinite(timestamp)) return '';
  const date = new Date(timestamp).toISOString().slice(0, 10);

  const rows = [];
  for (const entry of params || []) {
    const raw = Array.isArray(entry.value) ? entry.value[1] : entry.value;
    // Number(null) 是 0，先判空再判有限，否则空值会被当成 0 显示成「0.00」。
    if (raw == null || raw === '') continue;
    const value = Number(raw);
    if (!Number.isFinite(value)) continue;
    rows.push({ name: entry.seriesName || '总权益', value });
  }
  if (!rows.length) return '';

  const escape = (text) => String(text ?? '')
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

  const advance = advanceByDate?.get(date);
  const equity = equityByDate?.get(date);
  const lines = rows.map((row) =>
    `<div class="sim-tip-row"><span class="sim-tip-name">${escape(row.name)}</span>`
    + `<span class="sim-tip-value">${money(row.value)}</span></div>`
  );

  let detail = '';
  if (advance) {
    const tradeCount = Number(advance.resultSummary?.dayTradeCount || 0);
    const parts = [];
    if (advance.status === 'SUCCEEDED') {
      parts.push(`${tradeCount} 笔成交`);
      if (advance.resultSummary?.valuationComplete === false) parts.push('估值不完整');
    } else if (advance.status === 'FAILED') {
      parts.push(advanceErrorText(advance) || '推进失败');
    } else {
      parts.push(advance.status || '进行中');
    }
    detail = `<div class="sim-tip-detail">${escape(parts.join(' · '))}</div>`;
  } else if (equity) {
    // 实盘段却没有推进记录：这天要么没推进过，要么记录未加载，两种都要说明。
    detail = '<div class="sim-tip-detail">尚无推进记录</div>';
  } else {
    // 回测段本来就没有「推进记录」这回事，不该出现这句提示。
    detail = '';
  }

  const dailyReturn = equity?.dailyReturn;
  const rateLine = dailyReturn == null || !Number.isFinite(Number(dailyReturn))
    ? ''
    : `<div class="sim-tip-row"><span class="sim-tip-name">当日收益</span>`
      + `<span class="sim-tip-value ${Number(dailyReturn) > 0 ? 'is-rise' : Number(dailyReturn) < 0 ? 'is-fall' : ''}">`
      + `${(Number(dailyReturn) * 100).toFixed(2)}%</span></div>`;

  return `<div class="sim-tip">`
    + `<div class="sim-tip-date">${escape(date)}</div>`
    + lines.join('')
    + rateLine
    + detail
    + '</div>';
}

/**
 * 从交易日轴里算出「待推进区间」。
 *
 * <p>区间 = 会话已推进末日之后、且行情已就绪（未到最新就绪交易日）的交易日。
 * 这些日子数据齐了但还没推进计算，曲线在这里只能画出边界，不能插值。</p>
 *
 * <p>只取首个与末个交易日做区间标记：中间每一天都画出来会让 X 轴被大量空点撑开，
 * 而用户真正关心的是「还剩多少天没算」。</p>
 *
 * @param {Array<{date?: string, state?: string}>} days 交易日轴节点
 * @returns {{start: string, end: string, days: number} | null} 待推进区间
 */
/**
 * 读取图表基线色令牌。
 *
 * <p>回测段是参考线，不该抢实盘段的注意力：用中性灰蓝（--hx-chart-baseline），
 * 与净值线的深蓝（--hx-chart-equity）区分语义。</p>
 */
function chartBaselineColor() {
  if (typeof window === 'undefined') return '#98A6B3';
  const value = window.getComputedStyle(document.documentElement)
    .getPropertyValue('--hx-chart-baseline')
    .trim();
  return value || '#98A6B3';
}

/** 读取次要文字色，用于图例文字。 */
function chartMutedColor() {
  if (typeof window === 'undefined') return '#5C6B7A';
  const value = window.getComputedStyle(document.documentElement)
    .getPropertyValue('--hx-muted')
    .trim();
  return value || '#5C6B7A';
}

/**
 * 读取「待推进」提示色令牌。
 *
 * <p>用状态色 --hx-wait（橙），与方向色区分：这段区间表达的是「还没算」，不是涨跌。</p>
 */
function chartPendingColor() {
  if (typeof window === 'undefined') return '#d48806';
  const value = window.getComputedStyle(document.documentElement)
    .getPropertyValue('--hx-wait')
    .trim();
  return value || '#d48806';
}

function pnlClass(value) {
  const number = Number(value);
  if (!Number.isFinite(number) || number === 0) return '';
  return number > 0 ? 'sim-rise' : 'sim-fall';
}

/**
 * 方向色文本：盈亏为正显示红、为负显示绿，为零保持中性色。
 *
 * <p>把「方向色」和「状态色」分开：状态色只用于 Tag 与圆点，方向色只用于带正负号的数字。
 * antd 的 type 只接受 success/danger/secondary 等状态预设值，承载不了红涨绿跌，
 * 所以方向色必须走 className。</p>
 */
function DirectionText({ value, children, style, className }) {
  return (
    <Text className={[pnlClass(value), className].filter(Boolean).join(' ')} style={style}>
      {children}
    </Text>
  );
}

/**
 * 横向占比条：把若干「占用/剩余」金额按比例拼成一条。
 * 全部为 0 时退化为一段空槽，避免除零。
 */
function AllocationBar({ segments, height = 10, token }) {
  const total = segments.reduce((sum, segment) => sum + Math.max(0, Number(segment.value) || 0), 0);
  return (
    <div
      role="img"
      aria-label={segments.map((segment) => `${segment.label} ${money(segment.value)}`).join('，')}
      style={{
        display: 'flex',
        width: '100%',
        height,
        borderRadius: height / 2,
        overflow: 'hidden',
        background: token.colorFillSecondary
      }}
    >
      {total > 0 ? segments.map((segment) => {
        const ratio = (Math.max(0, Number(segment.value) || 0) / total) * 100;
        if (ratio <= 0) return null;
        return (
          <Tooltip key={segment.label} title={`${segment.label} ${money(segment.value)}（${ratio.toFixed(1)}%）`}>
            <span style={{ width: `${ratio}%`, background: segment.color, transition: 'width 200ms ease' }} />
          </Tooltip>
        );
      }) : null}
    </div>
  );
}

/** 占比条图例：色块 + 名称 + 金额 + 百分比。 */
function AllocationLegend({ segments }) {
  const total = segments.reduce((sum, segment) => sum + Math.max(0, Number(segment.value) || 0), 0);
  return (
    <Space wrap size={16}>
      {segments.map((segment) => {
        const ratio = total > 0 ? (Math.max(0, Number(segment.value) || 0) / total) * 100 : 0;
        return (
          <Space key={segment.label} size={6}>
            <span style={{ display: 'inline-block', width: 8, height: 8, borderRadius: 2, background: segment.color }} />
            <Text type="secondary">{segment.label}</Text>
            <Text strong>{money(segment.value)}</Text>
            <Text type="secondary">{ratio.toFixed(1)}%</Text>
          </Space>
        );
      })}
    </Space>
  );
}

/** 账户总览卡片里的一格指标：小标签 + 大数值 + 可选副文本。 */
function MetricBlock({ label, value, valueClass, hint }) {
  return (
    <div style={{ minWidth: 140 }}>
      <Text type="secondary" style={{ fontSize: 12 }}>{label}</Text>
      <Title level={4} style={{ margin: '2px 0 0' }}>
        <Text className={valueClass || undefined} style={{ fontSize: 'inherit' }}>{value}</Text>
      </Title>
      {hint ? <Text type="secondary" style={{ fontSize: 12 }}>{hint}</Text> : null}
    </div>
  );
}

/**
 * 资金账户总览：把虚拟资金池的占用与剩余讲清楚。
 *
 * <p>顶部四个指标回答「一共多少、赚了多少、还能用多少」；下方占比条与图例把
 * 「已划拨 vs 可用余额」按初始资金的比例可视化，避免只看一串数字。</p>
 */
function CapitalOverview({ account, token }) {
  const initialCapital = Number(account?.initialCapital) || 0;
  const allocated = Number(account?.allocated) || 0;
  const available = Number(account?.cashBalance) || 0;
  const totalPnl = Number(account?.totalPnl);
  const segments = [
    { label: '已划拨', value: allocated, color: token.colorPrimary },
    { label: '可用余额', value: available, color: token.colorSuccess }
  ];
  return (
    <Card
      title="资金账户"
      extra={<Text type="secondary">模拟盘虚拟资金池，新建会话从这里划拨启动资金</Text>}
    >
      <Space direction="vertical" size={16} style={{ width: '100%' }}>
        <Space wrap size={48}>
          <MetricBlock label="总资产" value={money(account?.totalAssets)} hint="可用余额 + 在仓市值" />
          <MetricBlock
            label="总收益"
            value={`${moneyDelta(totalPnl) ?? '--'}`}
            valueClass={pnlClass(totalPnl)}
            hint={`收益率 ${moneyPercent(account?.totalReturnRate, { signed: true })}`}
          />
          <MetricBlock
            label="可用余额"
            value={money(available)}
            hint={`占初始 ${initialCapital > 0 ? ((available / initialCapital) * 100).toFixed(1) : '0.0'}%`}
          />
          <MetricBlock
            label="已划拨"
            value={money(allocated)}
            hint={`占初始 ${initialCapital > 0 ? ((allocated / initialCapital) * 100).toFixed(1) : '0.0'}%`}
          />
        </Space>
        <Space direction="vertical" size={8} style={{ width: '100%' }}>
          <AllocationBar segments={segments} token={token} />
          <AllocationLegend segments={segments} />
        </Space>
        <Text type="secondary" style={{ fontSize: 12 }}>
          初始资金 {money(account?.initialCapital)} · 已实现盈亏 {moneyDelta(account?.realizedPnl) ?? '--'} ·
          浮动盈亏 {moneyDelta(account?.unrealizedPnl) ?? '--'}
        </Text>
      </Space>
    </Card>
  );
}

export default function SimulatorSessions() {
  const { sessionId } = useParams();
  if (sessionId) {
    return <SimulatorSessionDetail sessionId={sessionId} />;
  }
  return <SimulatorSessionList />;
}

function SimulatorSessionList() {
  const navigate = useNavigate();
  const { token } = theme.useToken();
  const [searchParams, setSearchParams] = useSearchParams();
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [creating, setCreating] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [succeededRuns, setSucceededRuns] = useState([]);
  const [runsLoading, setRunsLoading] = useState(false);
  const [selectedRunId, setSelectedRunId] = useState('');
  const [eligibility, setEligibility] = useState(null);
  const [eligibilityLoading, setEligibilityLoading] = useState(false);
  // 资金账户：新建会话的启动资金从这里的可用余额划拨
  const [capitalAccount, setCapitalAccount] = useState(null);
  const [capitalAmount, setCapitalAmount] = useState(null);
  // 资金流水（划拨/结算），用于对账
  const [capitalLedger, setCapitalLedger] = useState([]);
  const [ledgerLoading, setLedgerLoading] = useState(false);
  const [selectedSessionIds, setSelectedSessionIds] = useState([]);
  const [bulkLoading, setBulkLoading] = useState(false);
  const [bulkResult, setBulkResult] = useState(null);
  // 「盈亏」列的排序方向：null 表示未排序（保持接口返回的顺序）
  const [pnlSortOrder, setPnlSortOrder] = useState(null);
  const sourceBacktestRunId = searchParams.get('sourceBacktestRunId') || '';

  const loadCapital = useCallback(async () => {
    try {
      const account = await typedSimulatorClient.getCapitalAccount();
      setCapitalAccount(account);
      return account;
    } catch {
      setCapitalAccount(null);
      return null;
    }
  }, []);

  const loadLedger = useCallback(async () => {
    setLedgerLoading(true);
    try {
      const page = await typedSimulatorClient.getCapitalLedger(50);
      setCapitalLedger(page?.items || []);
    } catch {
      setCapitalLedger([]);
    } finally {
      setLedgerLoading(false);
    }
  }, []);

  // 打开创建弹窗时刷新余额，保证划拨前看到的是最新可用资金
  useEffect(() => {
    if (createOpen) loadCapital();
  }, [createOpen, loadCapital]);

  // 列表与账户总览共用同一份资金数据：进页面即加载，刷新时一起重取
  useEffect(() => { loadCapital(); }, [loadCapital]);

  useEffect(() => { loadLedger(); }, [loadLedger]);

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const page = await typedSimulatorClient.listSessions();
      setItems(page?.items || []);
    } catch (err) {
      setError(err?.message || '加载失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  // 列表、账户总览、流水三者口径同源，刷新时一起重取，避免出现「列表已更新但余额还是旧的」
  const refresh = useCallback(() => {
    load();
    loadCapital();
    loadLedger();
  }, [load, loadCapital, loadLedger]);

  // 会话在资金账户中的占用明细（划拨/市值/盈亏），按 sessionId 索引供列表列取用
  const positionBySession = useMemo(() => new Map(
    (capitalAccount?.sessions || []).map((position) => [position.sessionId, position])
  ), [capitalAccount]);

  // 列表行补上总盈亏金额后按需排序：排序键来自资金账户的占用明细，
  // 会话接口本身不带盈亏，只能在这里把两个来源拼起来。
  const sessionRows = useMemo(() => items.map((item) => ({
    ...item,
    pnl: positionBySession.get(item.id)?.pnl ?? null
  })), [items, positionBySession]);
  const sortedSessionRows = useMemo(
    () => sortSessionsByPnl(sessionRows, pnlSortOrder),
    [sessionRows, pnlSortOrder]
  );

  const availableBalance = Number(capitalAccount?.cashBalance) || 0;
  const initialCapitalNum = Number(capitalAccount?.initialCapital) || 0;
  // 启动资金：显式填写优先；留空时沿用所选回测快照里的初始资金（与服务端回退口径一致）
  const selectedRun = useMemo(
    () => succeededRuns.find((run) => run.runId === selectedRunId) || null,
    [succeededRuns, selectedRunId]
  );
  const backtestInitialCapital = useMemo(() => {
    const value = Number(selectedRun?.requestSnapshot?.initialCapital);
    return Number.isFinite(value) && value > 0 ? value : null;
  }, [selectedRun]);
  const effectiveCapital = capitalAmount != null ? Number(capitalAmount) : backtestInitialCapital;
  const capitalTooLarge = effectiveCapital != null && effectiveCapital > availableBalance;
  const simulationBlocked = eligibility != null && !eligibility.eligible;

  // 创建前先预检来源回测的模拟资格；不要等用户填完资金才在 POST 里吃 400。
  useEffect(() => {
    if (!selectedRunId) {
      setEligibility(null);
      return undefined;
    }
    let alive = true;
    if (typeof typedBacktestClient.checkSimulationEligibility !== 'function') {
      setEligibility(null);
      setEligibilityLoading(false);
      return undefined;
    }
    setEligibilityLoading(true);
    typedBacktestClient.checkSimulationEligibility(selectedRunId)
      .then((result) => {
        if (alive) setEligibility(result);
      })
      .catch(() => {
        // 预检失败不阻断创建：服务端仍会做最终校验，但页面不伪造“可模拟”。
        if (alive) setEligibility(null);
      })
      .finally(() => {
        if (alive) setEligibilityLoading(false);
      });
    return () => { alive = false; };
  }, [selectedRunId]);

  const stopAutoCreate = useCallback(() => {
    setCreating(false);
    setSearchParams({});
  }, [setSearchParams]);

  const createFromBacktest = useCallback(async (runId) => {
    if (!runId) {
      message.warning('请选择一次成功回测');
      return;
    }
    if (capitalAmount != null && capitalAmount <= 0) {
      message.warning('启动资金必须大于 0');
      return;
    }
    if (capitalTooLarge) {
      message.warning(`启动资金不能超过可用余额 ${money(availableBalance)}`);
      return;
    }
    if (simulationBlocked) {
      const reason = eligibility?.blockers?.map((item) => item.message).filter(Boolean).join('；');
      message.error(reason || '该回测不支持创建模拟会话');
      return;
    }
    setCreating(true);
    setError('');
    try {
      const session = await createSessionOnce(runId, capitalAmount);
      message.success('模拟会话已创建');
      setCreateOpen(false);
      setSelectedRunId('');
      setSearchParams({});
      navigate(`/sim/${encodeURIComponent(session.id)}`, { replace: true });
    } catch (err) {
      setError(err?.message || '创建失败');
      message.error(err?.message || '创建失败');
    } finally {
      setCreating(false);
    }
  }, [navigate, setSearchParams, capitalAmount, capitalTooLarge, availableBalance,
      simulationBlocked, eligibility]);

  useEffect(() => {
    if (!sourceBacktestRunId) {
      return undefined;
    }
    let alive = true;
    setCreateOpen(true);
    setRunsLoading(true);
    setSelectedRunId('');
    setCapitalAmount(null);
    setError('');

    // 来源回测只负责预选创建表单，绝不能绕过资金确认直接创建会话。
    Promise.allSettled([
      loadCapital(),
      typedBacktestClient.getRun(sourceBacktestRunId)
    ]).then(async ([capitalResult, runResult]) => {
      if (!alive) return;

      if (runResult.status === 'fulfilled' && runResult.value) {
        const run = runResult.value;
        const account = capitalResult.status === 'fulfilled' ? capitalResult.value : null;
        const available = Number(account?.cashBalance) || 0;
        const requested = Number(run?.requestSnapshot?.initialCapital);
        setSucceededRuns([run]);
        setSelectedRunId(run.runId || sourceBacktestRunId);
        if (available > 0 && Number.isFinite(requested) && requested > 0) {
          setCapitalAmount(Math.floor(Math.min(requested, available)));
        }
      } else {
        setSucceededRuns([]);
        setError(runResult.reason?.message || '加载来源回测失败');
        try {
          const page = await typedBacktestClient.listRuns({ status: 'succeeded', pageSize: 50 });
          if (alive) setSucceededRuns(page?.items || []);
        } catch (err) {
          if (alive) message.error(err?.message || '加载成功回测失败');
        }
      }

      if (alive) {
        setRunsLoading(false);
        setSearchParams({}, { replace: true });
      }
    }).catch((err) => {
        if (!alive) return;
        setError(err?.message || '加载来源回测失败');
        setRunsLoading(false);
        setSearchParams({}, { replace: true });
      });

    return () => {
      alive = false;
    };
  }, [sourceBacktestRunId, loadCapital, setSearchParams]);

  const openCreate = async () => {
    setCreateOpen(true);
    setSelectedRunId('');
    setCapitalAmount(null);
    setRunsLoading(true);
    try {
      const page = await typedBacktestClient.listRuns({ status: 'succeeded', pageSize: 50 });
      setSucceededRuns(page?.items || []);
    } catch (err) {
      setSucceededRuns([]);
      message.error(err?.message || '加载成功回测失败');
    } finally {
      setRunsLoading(false);
    }
  };

  const selectedSessions = items.filter((item) => selectedSessionIds.includes(item.id));
  const pauseSessions = selectedSessions.filter((item) => item.status === 'RUNNING');
  const startSessions = selectedSessions.filter((item) => item.status === 'CREATED' || item.status === 'PAUSED');
  const busySessions = selectedSessions.filter((item) => item.status !== 'STOPPED');
  // 已删除会话的流水仍会保留用于对账，列表里已不存在，故不能再跳详情
  const knownSessionIds = useMemo(() => new Set(items.map((item) => item.id)), [items]);

  const runBulkAction = async (action) => {
    const targets = action === 'pause' ? pauseSessions : startSessions;
    if (!targets.length || targets.length > 20 || bulkLoading) return;
    setBulkLoading(true);
    setBulkResult(null);
    try {
      const outcomes = await Promise.allSettled(targets.map((item) => (
        action === 'pause'
          ? typedSimulatorClient.pauseSession(item.id)
          : typedSimulatorClient.startSession(item.id)
      )));
      const results = outcomes.map((outcome, index) => ({
        sessionId: targets[index].id,
        status: outcome.status,
        error: outcome.status === 'rejected'
          ? outcome.reason?.message || String(outcome.reason || '请求失败')
          : undefined
      }));
      const failed = results.filter((result) => result.status === 'rejected');
      setBulkResult({ action: action === 'pause' ? '暂停' : '启动', succeeded: results.length - failed.length, failed });
      setSelectedSessionIds([]);
      await load();
    } finally {
      setBulkLoading(false);
    }
  };

  /** 删除若干会话；未停止的会由后端先结算回收资金，失败按会话逐个回报。 */
  const runDelete = async (sessionIds) => {
    if (!sessionIds.length || sessionIds.length > 20 || bulkLoading) return;
    setBulkLoading(true);
    setBulkResult(null);
    try {
      const outcomes = await Promise.allSettled(
        sessionIds.map((sessionId) => typedSimulatorClient.deleteSession(sessionId))
      );
      const results = outcomes.map((outcome, index) => ({
        sessionId: sessionIds[index],
        status: outcome.status,
        error: outcome.status === 'rejected'
          ? outcome.reason?.message || String(outcome.reason || '请求失败')
          : undefined
      }));
      const failed = results.filter((result) => result.status === 'rejected');
      setBulkResult({ action: '删除', succeeded: results.length - failed.length, failed });
      setSelectedSessionIds((ids) => ids.filter((id) => !sessionIds.includes(id)));
      await refresh();
    } finally {
      setBulkLoading(false);
    }
  };

  const confirmDelete = (session) => {
    Modal.confirm({
      title: `删除会话「${session.sourceStrategyName || '未命名策略'}」？`,
      content: session.status === 'STOPPED'
        ? '会话已停止，删除会移除它的推进记录、成交、持仓与净值曲线，不可恢复。资金流水保留用于对账。'
        : '该会话仍在占用资金：删除会先按当前市值停止并结算，把资金回收进资金池，再移除会话及其历史记录。不可恢复。',
      okText: '确认删除',
      okButtonProps: { danger: true },
      cancelText: '取消',
      onOk: () => runDelete([session.id])
    });
  };

  const confirmBulkDelete = () => {
    if (!selectedSessionIds.length) return;
    Modal.confirm({
      title: `删除所选 ${selectedSessionIds.length} 个会话？`,
      content: busySessions.length
        ? `其中 ${busySessions.length} 个仍在占用资金，删除会先按当前市值停止并结算，把资金回收进资金池。历史记录一并移除，不可恢复。`
        : '所选会话均已停止，删除会移除它们的历史记录，不可恢复。资金流水保留用于对账。',
      okText: '确认删除',
      okButtonProps: { danger: true },
      cancelText: '取消',
      onOk: () => runDelete([...selectedSessionIds])
    });
  };

  const createPanel = createOpen ? (
    <Card
      title={<Title level={4} style={{ margin: 0 }}>创建模拟会话</Title>}
      extra={<Button size="small" onClick={() => setCreateOpen(false)}>收起</Button>}
    >
      <Paragraph type="secondary" style={{ marginBottom: 12 }}>
        仅可绑定 succeeded 回测。创建后空仓起步，默认从回测结束日的下一交易日开始；
        若该日行情尚未就绪，会话仍可创建，待数据更新后再「推进一天 / 推进到最新」。
      </Paragraph>
      <Alert
        type="warning"
        showIcon
        style={{ marginBottom: 12 }}
        message="模拟不等于真实交易"
        description="纸面撮合，不接券商，结果仅供研究。"
      />
      <Select
        showSearch
        optionFilterProp="label"
        style={{ width: '100%' }}
        placeholder={runsLoading ? '加载成功回测…' : '选择成功回测'}
        loading={runsLoading}
        value={selectedRunId || undefined}
        onChange={setSelectedRunId}
        options={succeededRuns.map((run) => ({ value: run.runId, label: backtestLabel(run) }))}
        notFoundContent={runsLoading ? '加载中…' : '暂无成功回测，请先完成一次回测'}
      />
      {eligibilityLoading ? (
        <Text type="secondary" style={{ display: 'block', marginTop: 8, fontSize: 12 }}>
          正在检查该回测的模拟兼容性…
        </Text>
      ) : null}
      {simulationBlocked ? (
        <Alert
          type="error"
          showIcon
          style={{ marginTop: 12 }}
          message="这次回测不能直接创建模拟会话"
          description={(
            <ul style={{ margin: 0, paddingLeft: 18 }}>
              {(eligibility?.blockers || []).map((item) => (
                <li key={item.code || item.message}>{item.message || item.code}</li>
              ))}
            </ul>
          )}
        />
      ) : null}
      <div style={{ marginTop: 16 }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', marginBottom: 6 }}>
          <Text>启动资金</Text>
          {capitalAccount ? (
            <Text type="secondary" style={{ fontSize: 12 }}>
              可用 {money(availableBalance)} / 已划拨 {money(capitalAccount.allocated)} / 总额 {money(capitalAccount.initialCapital)}
            </Text>
          ) : null}
        </div>
        <InputNumber
          style={{ width: '100%' }}
          min={1}
          step={100000}
          status={capitalTooLarge ? 'error' : undefined}
          placeholder={
            backtestInitialCapital != null
              ? `留空则沿用回测初始资金 ${money(backtestInitialCapital)}`
              : '留空则沿用回测的初始资金'
          }
          value={capitalAmount}
          onChange={setCapitalAmount}
          formatter={(v) => (v == null || v === '' ? '' : `${v}`.replace(/\B(?=(\d{3})+(?!\d))/g, ','))}
          parser={(v) => (v ? Number(String(v).replace(/,/g, '')) : null)}
        />
        <Space wrap size={8} style={{ marginTop: 8 }}>
          <Text type="secondary" style={{ fontSize: 12 }}>按可用余额填充</Text>
          {[0.25, 0.5, 1].map((ratio) => (
            <Button
              key={ratio}
              size="small"
              disabled={availableBalance <= 0}
              onClick={() => setCapitalAmount(Math.floor(availableBalance * ratio))}
            >
              {ratio * 100}%
            </Button>
          ))}
          <Button size="small" onClick={() => setCapitalAmount(null)}>沿用回测资金</Button>
        </Space>
        <div style={{ marginTop: 12 }}>
          {effectiveCapital != null ? (
            <Space direction="vertical" size={8} style={{ width: '100%' }}>
              <AllocationBar
                height={8}
                token={token}
                segments={[
                  { label: '本次划拨', value: effectiveCapital, color: token.colorPrimary },
                  { label: '划拨后可用', value: Math.max(0, availableBalance - effectiveCapital), color: token.colorSuccess }
                ]}
              />
              <Text type={capitalTooLarge ? 'danger' : 'secondary'} style={{ fontSize: 12 }}>
                本次划拨 {money(effectiveCapital)}
                {initialCapitalNum > 0 ? `（占总额 ${((effectiveCapital / initialCapitalNum) * 100).toFixed(1)}%）` : ''}
                {capitalTooLarge
                  ? `，超出可用余额 ${money(availableBalance)}，请调小`
                  : `，划拨后剩余可用 ${money(availableBalance - effectiveCapital)}`}
              </Text>
            </Space>
          ) : (
            <Text type="secondary" style={{ fontSize: 12 }}>
              未填写金额，将沿用所选回测的初始资金
            </Text>
          )}
        </div>
      </div>
      <Space style={{ marginTop: 16 }}>
        <Button
          type="primary"
          loading={creating}
          disabled={!selectedRunId || capitalTooLarge || simulationBlocked || eligibilityLoading}
          onClick={() => createFromBacktest(selectedRunId)}
        >
          创建并进入
        </Button>
        <Button onClick={() => setCreateOpen(false)}>取消</Button>
      </Space>
    </Card>
  ) : null;

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Space wrap style={{ justifyContent: 'space-between', width: '100%' }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>模拟交易</Title>
          <Text type="secondary">模拟不等于真实交易。选择成功回测创建会话，从回测结束下一交易日起空仓推进。</Text>
        </div>
        <Space>
          <Button type="primary" icon={<PlusOutlined />} onClick={openCreate} disabled={creating}>
            创建模拟会话
          </Button>
          <Button onClick={refresh} icon={<ReloadOutlined />} loading={loading || creating}>刷新</Button>
        </Space>
      </Space>
      {createPanel}
      {creating && (
        <Alert
          type="info"
          showIcon
          message="正在创建模拟会话…"
          action={<Button size="small" onClick={stopAutoCreate}>取消</Button>}
        />
      )}
      {error && <Alert type="error" showIcon message={error} action={<Button onClick={refresh}>重试</Button>} />}
      {capitalAccount ? <CapitalOverview account={capitalAccount} token={token} /> : null}
      {selectedSessionIds.length > 0 ? (
        <Space wrap aria-live="polite">
          <Text>已选择 {selectedSessionIds.length} 个会话</Text>
          {pauseSessions.length > 0 ? (
            <Button loading={bulkLoading} disabled={selectedSessionIds.length > 20} onClick={() => runBulkAction('pause')}>
              暂停 {pauseSessions.length} 个
            </Button>
          ) : null}
          {startSessions.length > 0 ? (
            <Button loading={bulkLoading} disabled={selectedSessionIds.length > 20} onClick={() => runBulkAction('start')}>
              启动 {startSessions.length} 个
            </Button>
          ) : null}
          <Button danger loading={bulkLoading} disabled={selectedSessionIds.length > 20} onClick={confirmBulkDelete}>
            删除 {selectedSessionIds.length} 个
          </Button>
        </Space>
      ) : null}
      {bulkResult ? (
        <Alert
          type={bulkResult.failed.length ? 'warning' : 'success'}
          showIcon
          message={`${bulkResult.action} ${bulkResult.succeeded} 个成功，${bulkResult.failed.length} 个失败`}
          description={bulkResult.failed.length ? (
            <ul style={{ margin: 0, paddingInlineStart: 20 }}>
              {bulkResult.failed.map((result) => (
                <li key={result.sessionId}>{result.sessionId}：{result.error}</li>
              ))}
            </ul>
          ) : undefined}
        />
      ) : null}
      <Card loading={loading && !creating}>
        {!loading && !creating && items.length === 0 ? (
          <Empty description="暂无模拟会话">
            <Button type="primary" icon={<PlusOutlined />} onClick={openCreate}>创建模拟会话</Button>
          </Empty>
        ) : (
          <Table
            rowKey="id"
            dataSource={sortedSessionRows}
            pagination={false}
            rowSelection={{
              selectedRowKeys: selectedSessionIds,
              onChange: (keys) => {
                setSelectedSessionIds(keys);
                setBulkResult(null);
              },
              // 所有状态都可勾选：暂停/启动只对状态匹配的生效，删除则对所有生效
              getCheckboxProps: (row) => ({
                disabled: selectedSessionIds.length >= 20 && !selectedSessionIds.includes(row.id)
              })
            }}
            onRow={(row) => ({
              onClick: (event) => {
                if (event.target.closest('.ant-table-selection-column')) return;
                navigate(`/sim/${encodeURIComponent(row.id)}`);
              },
              style: { cursor: 'pointer' }
            })}
            columns={[
              {
                title: '策略',
                key: 'strategy',
                render: (_, row) => {
                  return (
                    <div>
                      <div><Text strong>{row.sourceStrategyName || '未命名策略'}</Text></div>
                      <Text type="secondary" style={{ fontSize: 12 }}>
                        {formatDateRange(row.sourceDateRange || {}) || '—'} · <code>{row.id}</code>
                      </Text>
                    </div>
                  );
                }
              },
              {
                title: '状态',
                dataIndex: 'status',
                width: 100,
                render: (value) => <StatusTag status={value} />
              },
              {
                title: '已推进至',
                dataIndex: 'asofDate',
                width: 130,
                render: (value) => value || '尚未推进'
              },
              {
                title: '划拨资金',
                key: 'allocated',
                width: 140,
                align: 'right',
                render: (_, row) => money(positionBySession.get(row.id)?.allocated ?? row.initialCapital)
              },
              {
                title: '在仓市值',
                key: 'currentValue',
                width: 150,
                align: 'right',
                render: (_, row) => {
                  const position = positionBySession.get(row.id);
                  if (!position || position.currentValue == null) return money(row.cash);
                  if (position.valuationComplete) return money(position.currentValue);
                  return (
                    <Tooltip title="缺行情价，暂按启动资金近似，推进后自动校正">
                      <Text type="warning">{money(position.currentValue)} ≈</Text>
                    </Tooltip>
                  );
                }
              },
              {
                title: '盈亏',
                key: 'pnl',
                width: 160,
                align: 'right',
                // 受控排序：方向状态存在页面里，行序由 sortSessionsByPnl 计算。
                // 不用 antd 内置比较函数是因为它降序时会把结果整体取反，
                // 「--」（没估值的会话）就会从沉底跳到最前。
                sorter: true,
                sortOrder: pnlSortOrder,
                sortDirections: ['ascend', 'descend'],
                // 默认提示是英文（Click to cancel sorting），换成中文说明排的是金额
                showSorterTooltip: { target: 'sorter-icon', title: '按总盈亏金额排序' },
                onHeaderCell: () => ({
                  onClick: () => setPnlSortOrder(nextPnlSortOrder(pnlSortOrder)),
                  // antd 的键盘处理只触发它自己的排序器，受控下不会改我们的状态，
                  // 这里自己接一份，保证键盘用户也能排序。
                  onKeyDown: (event) => {
                    if (event.keyCode === 13) {
                      setPnlSortOrder(nextPnlSortOrder(pnlSortOrder));
                    }
                  }
                }),
                render: (_, row) => {
                  const position = positionBySession.get(row.id);
                  if (!position || position.pnl == null) return '--';
                  const allocated = Number(position.allocated) || 0;
                  const ratio = allocated > 0 ? Number(position.pnl) / allocated : null;
                  return (
                    <div className="sim-position-pnl">
                      <DirectionText value={position.pnl}>{moneyDelta(position.pnl) ?? '--'}</DirectionText>
                      {ratio != null ? (
                        <DirectionText value={position.pnl} className="sim-position-pnl-rate">
                          {moneyPercent(ratio, { signed: true })}
                        </DirectionText>
                      ) : null}
                    </div>
                  );
                }
              },
              {
                title: '更新时间',
                dataIndex: 'updatedAt',
                width: 170,
                render: (value) => value ? String(value).replace('T', ' ').slice(0, 19) : '—'
              },
              {
                title: '操作',
                key: 'actions',
                width: 80,
                render: (_, row) => (
                  <Button
                    type="link"
                    size="small"
                    danger
                    style={{ paddingInline: 0 }}
                    onClick={(event) => {
                      event.stopPropagation();
                      confirmDelete(row);
                    }}
                  >
                    删除
                  </Button>
                )
              }
            ]}
          />
        )}
      </Card>
      <Card
        title="资金流水"
        extra={<Text type="secondary">划拨 / 结算归还，用于对账</Text>}
        loading={ledgerLoading && capitalLedger.length === 0}
      >
        {capitalLedger.length === 0 ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无资金流水" />
        ) : (
          <Table
            rowKey="id"
            dataSource={capitalLedger}
            pagination={false}
            size="small"
            columns={[
              {
                title: '时间',
                dataIndex: 'createdAt',
                width: 180,
                render: (value) => value ? String(value).replace('T', ' ').slice(0, 19) : '—'
              },
              {
                title: '类型',
                dataIndex: 'entryType',
                width: 110,
                render: (value) => (
                  <Tag color={value === 'ALLOCATE' ? 'blue' : 'green'}>
                    {value === 'ALLOCATE' ? '划拨' : value === 'SETTLE' ? '结算归还' : value}
                  </Tag>
                )
              },
              {
                title: '会话',
                dataIndex: 'sessionId',
                render: (value) => {
                  if (!value) return '—';
                  // 已删除会话的流水仍保留用于对账，此时没有详情可跳
                  if (!knownSessionIds.has(value)) {
                    return (
                      <Tooltip title="该会话不在当前列表中，可能已删除">
                        <Text type="secondary"><code>{value}</code></Text>
                      </Tooltip>
                    );
                  }
                  return <Link to={`/sim/${encodeURIComponent(value)}`}><code>{value}</code></Link>;
                }
              },
              {
                title: '金额',
                dataIndex: 'amount',
                width: 150,
                align: 'right',
                render: (value, row) => {
                  const signed = moneyDelta(row.entryType === 'ALLOCATE' ? -Number(value) : Number(value));
                  return <Text type={row.entryType === 'ALLOCATE' ? 'secondary' : 'success'}>{signed ?? '--'}</Text>;
                }
              },
              {
                title: '余额',
                dataIndex: 'cashBalanceAfter',
                width: 150,
                align: 'right',
                render: money
              },
              {
                title: '备注',
                dataIndex: 'note',
                width: 150,
                render: (value) => value || '—'
              }
            ]}
          />
        )}
      </Card>
    </Space>
  );
}

/**
 * 主图下方的数字行：只留四个决策必需的数。
 *
 * <p>原「账户快照」卡有 6 格指标，但「当日成交」在下方成交表里就有、
 * 「浮动盈亏」在持仓表里也有，重复出现只会让人对不上号。这里改成 4 格：
 * 总权益、可用现金、持仓市值、当日盈亏。</p>
 *
 * <p>口径与原快照一致：取选中交易日的时点值，不是当前最新值。</p>
 */
function AccountStatStrip({ equityPoint, positions, trades, comparison, benchmarkName }) {
  const cash = Number(equityPoint?.cash);
  const positionValue = Number(equityPoint?.positionValue);
  const totalValue = Number(equityPoint?.totalValue);
  const dailyReturn = equityPoint?.dailyReturn;
  const unrealized = positions.reduce(
    (sum, position) => sum + ((Number(position.marketPrice) - Number(position.avgCost)) * Number(position.quantity)),
    0
  );

  if (!equityPoint) {
    return (
      <div className="sim-stat-strip is-empty">
        <Text type="secondary">该交易日没有完整收盘估值，账户指标不可用</Text>
      </div>
    );
  }

  const totalReturn = (totalValue - Number(equityPoint.initialCapital || 0)) / Number(equityPoint.initialCapital || 1);
  const buyCount = trades.filter((row) => row.side === 'buy').length;
  const sellCount = trades.filter((row) => row.side === 'sell').length;
  const simulatorInterval = comparison?.simulator?.interval;
  const simulatorBenchmark = comparison?.simulator?.benchmarkReturn;
  const simulatorExcess = comparison?.simulator?.excessReturn;

  const stat = (label, value, hint, tone, big) => (
    <div className="sim-stat">
      <p className="label">{label}</p>
      <p className={`value num${big ? ' big' : ''}${tone ? ` ${tone}` : ''}`}>{value}</p>
      <p className={`hint${tone ? ` ${tone}` : ''}`}>{hint}</p>
    </div>
  );

  const excessHint = simulatorExcess == null
    ? '基准数据缺失，暂不能比较'
    : `策略 ${moneyPercent(simulatorInterval?.totalReturn, { signed: true })} · 基准 ${moneyPercent(simulatorBenchmark, { signed: true })}`;

  return (
    <div className="sim-stat-strip">
      {stat(
        '总权益',
        money(totalValue),
        `${moneyDelta(totalValue - Number(equityPoint.initialCapital || 0)) ?? '--'} · ${moneyPercent(totalReturn, { signed: true })}`,
        pnlClass(totalReturn - 0),
        true
      )}
      {stat(
        '可用现金',
        money(cash),
        `占权益 ${moneyPercent(cash / totalValue, { signed: false })}`
      )}
      {stat(
        '持仓市值',
        money(positionValue),
        `${positions.length} 只标的 · 浮动 ${moneyDelta(unrealized) ?? '--'}`
      )}
      {stat(
        '当日盈亏',
        moneyDelta(dailyReturn == null ? null : totalValue * dailyReturn / (1 + dailyReturn)),
        dailyReturn == null
          ? `成交 ${trades.length} 笔`
          : `${moneyPercent(dailyReturn, { signed: true })} · 成交 ${trades.length} 笔（买 ${buyCount} · 卖 ${sellCount}）`,
        dailyReturn == null ? '' : pnlClass(dailyReturn)
      )}
      {stat(
        `超额收益（同期${benchmarkName}）`,
        moneyPercent(simulatorExcess, { signed: true }),
        excessHint,
        simulatorExcess == null ? '' : pnlClass(simulatorExcess)
      )}
    </div>
  );
}

/**
 * 当日诊断：把「这一天到底发生了什么」说清楚。
 *
 * <p>回答三个问题：成交了几笔、委托被拒了几次、当日推进健不健康。
 * 尤其「0 笔成交」必须区分「策略没信号」与「有委托被风控拒绝」——
 * 这两件事对用户的含义完全相反，页面必须给得出答案。</p>
 */
function DayDiagnosis({
  tradeDate,
  equityPoint,
  trades,
  positions = [],
  riskEvents,
  advanceSummary,
  sessionStatus,
  benchmarkName = '沪深300'
}) {
  const dayRisk = riskEvents.filter((row) => {
    const created = String(row?.createdAt || '');
    return created && created.slice(0, 10) === tradeDate;
  });
  const rejections = dayRisk.filter((row) => String(row?.message || '').includes('[ORDER_REJECTED]'));
  const signals = advanceSummary?.signalCount;
  const rejectionCount = advanceSummary?.rejectionCount;

  /*
   * 紧凑行：一行一个「标签 … 数值」。
   * 原来每个诊断项是一个 145px 的带边框盒子，七项铺下来比右侧持仓表还高，
   * 边框和底色抢走了文字的注意力。这里去掉盒子，让数字和文字成为主体。
   */
  const row = (key, label, value, hint, tone = '') => (
    <div className={`sim-diagnosis-row${tone ? ` ${tone}` : ''}`} key={key}>
      <span className="k">{label}</span>
      <span className="v">{value}</span>
      {hint ? <span className="hint">{hint}</span> : null}
    </div>
  );

  const rows = [];

  if (!equityPoint) {
    rows.push(row(
      'pending',
      '当日状态',
      '等待行情',
      `${tradeDate} 尚无完整收盘估值，该日没有成交、持仓与诊断结论`
    ));
  } else {
    const traded = trades.length > 0;
    rows.push(row(
      'trades',
      '当日成交',
      `${trades.length} 笔`,
      traded
        ? '当日有真实成交，策略已按信号建仓或减仓'
        : signals > 0
          ? `策略产生 ${signals} 笔委托但均未成交`
          : '策略当日无触发信号，非撮合故障'
    ));

    const rejectTotal = rejectionCount != null ? Number(rejectionCount) : rejections.length;
    rows.push(row(
      'reject',
      '风控拒单',
      `${rejectTotal} 次`,
      rejectTotal > 0
        ? (rejections[0]?.message || '[ORDER_REJECTED] 委托被拒绝').replace('[ORDER_REJECTED] ', '')
        : '当日没有被拒委托',
      rejectTotal > 0 ? 'is-err' : ''
    ));

    rows.push(row(
      'signals',
      '当日委托',
      signals != null ? `${signals} 笔` : '—',
      signals == null
        ? '本次推进未回传委托数'
        : signals > 0
          ? `策略产生 ${signals} 笔委托`
          : '策略当日没有产生委托'
    ));

    const buyCount = trades.filter((rowItem) => rowItem.side === 'buy').length;
    const sellCount = trades.filter((rowItem) => rowItem.side === 'sell').length;
    rows.push(row(
      'buysell',
      '当日买卖',
      `买 ${buyCount} · 卖 ${sellCount}`,
      traded ? '当日有真实成交' : '当日无成交'
    ));

    rows.push(row(
      'positions',
      '持仓标的',
      `${positions.length} 只`,
      positions.length > 0 ? '持仓明细见右侧列表' : '当日空仓'
    ));

    // 基准日收益优先取净值点：推进摘要可能没有回传这个字段，
    // 而净值点一定有（落库时一并写入），两处都没有才不显示。
    const benchmarkReturn = equityPoint?.benchmarkDailyReturn ?? advanceSummary?.benchmarkDailyReturn;
    if (benchmarkReturn != null && Number.isFinite(Number(benchmarkReturn))) {
      const rate = Number(benchmarkReturn);
      rows.push(row(
        'benchmark',
        `同期${benchmarkName}`,
        `${rate > 0 ? '+' : ''}${(rate * 100).toFixed(2)}%`,
        '当日基准涨跌，判断涨跌来自行情还是策略',
        rate > 0 ? 'is-rise' : rate < 0 ? 'is-fall' : ''
      ));
    }
  }

  const health = sessionStatus === 'RUNNING' ? '运行中' : sessionStatus === 'PAUSED' ? '已暂停' : sessionStatus === 'STOPPED' ? '已停止' : '未启动';
  rows.push(row(
    'health',
    '会话状态',
    health,
    advanceSummary?.valuationComplete === false
      ? '该日估值不完整，权益点未生成'
      : equityPoint
        ? '该日收盘估值完整'
        : '该日尚未推进'
  ));

  return <div className="sim-diagnosis-list">{rows}</div>;
}

function SimulatorSessionDetail({ sessionId }) {
  const navigate = useNavigate();
  const [session, setSession] = useState(null);
  const [positions, setPositions] = useState([]);
  const [trades, setTrades] = useState([]);
  const [riskEvents, setRiskEvents] = useState([]);
  const [equityCurve, setEquityCurve] = useState([]);
  // 源回测净值段：与实盘段接续成一条连续曲线，失败时降级为只画实盘段。
  const [backtestEquity, setBacktestEquity] = useState([]);
  // 源回测完整结果：对比条要用 benchmarkCurve 与成交笔数，不只是净值点。
  const [backtestResult, setBacktestResult] = useState(null);
  // 待推进区间：已推进末日之后、数据集最新就绪交易日之前的交易日。
  // 这些日子行情已就绪但还没算，曲线只画出区间边界，不插值、不外推。
  const [pendingRange, setPendingRange] = useState(null);
  const [advanceHistory, setAdvanceHistory] = useState([]);
  const [selectedTradeDate, setSelectedTradeDate] = useState(null);
  // 交易日时间轴：后端按真实交易日历给出逐日状态与买卖笔数，前端不自行推算交易日。
  const [timeline, setTimeline] = useState(null);
  const [timelineUnavailable, setTimelineUnavailable] = useState(false);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [advance, setAdvance] = useState(null);
  const [catchUpJob, setCatchUpJob] = useState(null);
  const [cashBeforeAdvance, setCashBeforeAdvance] = useState(null);
  const [error, setError] = useState('');
  const [detailTab, setDetailTab] = useState('positions');
  // 曲线上要画哪些线：默认全开，用户可关掉不关心的线。
  const [chartToggles, setChartToggles] = useState({ backtest: true, benchmark: true });
  // 「历史收益」与「策略表现对比」互斥展开：两个面板同时展开会把页面拉得很长。
  const [historyOpen, setHistoryOpen] = useState(false);
  const [compareOpen, setCompareOpen] = useState(false);
  const compareFoldRef = useRef(null);
  const chartSeries = useMemo(() => resolveChartSeriesVisibility(chartToggles), [chartToggles]);

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const [nextSession, nextPositions, nextTrades, nextRisk, nextCurve, nextHistory] = await Promise.all([
        typedSimulatorClient.getSession(sessionId),
        typedSimulatorClient.listPositions(sessionId),
        typedSimulatorClient.listTrades(sessionId, 200),
        typedSimulatorClient.listRiskEvents(sessionId),
        typedSimulatorClient.getEquityCurve(sessionId),
        // 推进记录默认一次拉完：页面上「推进历史」已经没有单独列表，
        // 悬停浮层与失败排查都要用到完整记录，分页加载会让信息缺失。
        loadAllAdvances(sessionId)
      ]);
      // 时间轴要覆盖「已推进末日 → 数据集就绪日」的整段待推进区间：
      // 默认窗口只有 21 天（后端上限 120 天）拿不到，所以按会话区间显式请求。
      // 起点取「模拟开始日再往前一段」：只看 asofDate 的话，更早的日期根本没加载，
      // 用户向左滑也看不到任何历史。这里多带一段历史，交给时间轴横向滚动查看。
      // 日历服务不可用时单独降级，不影响会话详情的其他数据。
      const nextTimeline = await loadTimelineRange(
        sessionId,
        resolveTimelineStart(nextSession),
        nextSession?.latestCompleteTradingDate || undefined
      ).catch(() => null);
      setSession(nextSession);
      if (nextTimeline) {
        setTimeline(nextTimeline);
        setTimelineUnavailable(false);
        setPendingRange(resolvePendingAdvanceRange(nextTimeline.days));
      } else {
        setTimeline(null);
        setTimelineUnavailable(true);
        setPendingRange(null);
      }
      setPositions(nextPositions?.items || []);
      setTrades(nextTrades?.items || []);
      setRiskEvents(nextRisk?.items || []);
      // 回测段按需加载：会话没有绑定回测、或回测结果尚未就绪时都不影响实盘曲线展示。
      const sourceRunId = nextSession?.sourceBacktestRunId;
      if (sourceRunId) {
        typedBacktestClient.getResult(sourceRunId)
          .then((result) => {
            const points = Array.isArray(result?.series?.equityCurve) ? result.series.equityCurve : [];
            setBacktestEquity(points);
            setBacktestResult(result);
          })
          .catch(() => {
            setBacktestEquity([]);
            setBacktestResult(null);
          });
      } else {
        setBacktestEquity([]);
        setBacktestResult(null);
      }
      const curveItems = nextCurve?.items || [];
      const historyItems = nextHistory?.items || [];
      setEquityCurve(curveItems);
      setAdvanceHistory(historyItems);
      // 默认选中会话**实际推进到**的日期，而不是净值曲线的最后一条：
      // 账本里可能残留未成功推进的净值点，取曲线末条会选到一个并未真正推进的日期，
      // 导致账户快照显示为空、「已推进至」与页面内容对不上。
      const asofDate = nextSession?.asofDate;
      const advancedCurve = asofDate
        ? curveItems.filter((point) => point.tradeDate <= asofDate)
        : curveItems;
      const latestDate = advancedCurve[advancedCurve.length - 1]?.tradeDate || asofDate;
      if (!selectedTradeDate && latestDate) setSelectedTradeDate(latestDate);
      return {
        session: nextSession,
        trades: nextTrades?.items || []
      };
    } catch (err) {
      setError(err?.message || '加载失败');
      return null;
    } finally {
      setLoading(false);
    }
  }, [sessionId]);

  useEffect(() => {
    if (!selectedTradeDate) return undefined;
    let alive = true;
    Promise.all([
      typedSimulatorClient.listPositions(sessionId, selectedTradeDate),
      typedSimulatorClient.listTrades(sessionId, 200, selectedTradeDate)
    ]).then(([nextPositions, nextTrades]) => {
      if (!alive) return;
      setPositions(nextPositions?.items || []);
      setTrades(nextTrades?.items || []);
    }).catch(() => {
      if (alive) setError('加载所选交易日的持仓和成交失败');
    });
    return () => { alive = false; };
  }, [sessionId, selectedTradeDate]);


  useEffect(() => { load(); }, [load]);

  useEffect(() => {
    const handleKeyDown = (event) => {
      const target = event.target;
      if (event.repeat || target?.closest?.(
        'input, textarea, select, [contenteditable]:not([contenteditable="false"]), [role="combobox"]'
      )) return;

      if (event.key === 'r') {
        event.preventDefault();
        load();
        return;
      }
      if (event.key !== '[' && event.key !== ']') return;

      const dates = [...new Set([
        ...equityCurve.map((point) => point.tradeDate),
        ...advanceHistory.map((row) => row.tradeDate)
      ].filter(Boolean))].sort();
      if (!dates.length) return;
      event.preventDefault();
      let currentIndex = dates.indexOf(selectedTradeDate);
      if (currentIndex < 0) currentIndex = event.key === '[' ? dates.length : -1;
      const nextIndex = currentIndex + (event.key === '[' ? -1 : 1);
      if (nextIndex >= 0 && nextIndex < dates.length) setSelectedTradeDate(dates[nextIndex]);
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [advanceHistory, equityCurve, load, selectedTradeDate]);

  useEffect(() => {
    const jobId = window.localStorage.getItem(`simulator-catch-up-job:${sessionId}`);
    if (!jobId) {
      setCatchUpJob(null);
      return undefined;
    }
    let alive = true;
    typedSimulatorClient.getCatchUpJob(sessionId, jobId).then((job) => {
      if (alive) setCatchUpJob(job);
    }).catch(() => {
      if (alive) {
        window.localStorage.removeItem(`simulator-catch-up-job:${sessionId}`);
        setCatchUpJob(null);
      }
    });
    return () => { alive = false; };
  }, [sessionId]);

  useEffect(() => {
    if (!catchUpJob || !['QUEUED', 'RUNNING'].includes(catchUpJob.status)) return undefined;
    let alive = true;
    const refresh = async () => {
      try {
        const next = await typedSimulatorClient.getCatchUpJob(sessionId, catchUpJob.jobId);
        if (!alive) return;
        const advanced = Number(next?.completedDays || 0) > Number(catchUpJob.completedDays || 0);
        setCatchUpJob(next);
        // 每推进一天就刷新会话、净值、持仓、成交等数据：用户要看到的是
        // 「今天推进出了什么结果」，而不是等整个追赶任务跑完才看到变化。
        // 任务结束时的刷新仍然要做，用来兜底最终状态。
        if (advanced || !['QUEUED', 'RUNNING'].includes(next.status)) await load();
      } catch (err) {
        // A transient read failure leaves the last durable progress visible while polling continues.
      }
    };
    const timer = setInterval(refresh, 1500);
    return () => {
      alive = false;
      clearInterval(timer);
    };
  }, [catchUpJob, sessionId, load]);

  useEffect(() => {
    if (!advance || !['QUEUED', 'RUNNING'].includes(advance.status)) return undefined;
    const timer = setInterval(async () => {
      try {
        const next = await typedSimulatorClient.getAdvance(sessionId, advance.id);
        setAdvance(next);
        if (next.status === 'SUCCEEDED' || next.status === 'FAILED') {
          const refreshed = await load();
          if (next.status === 'SUCCEEDED') {
            setSelectedTradeDate(next.tradeDate);
            const dayTrades = (refreshed?.trades || []).filter(
              (row) => dayKey(row.executedAt) === dayKey(next.tradeDate)
                || dayKey(row.tradeDate) === dayKey(next.tradeDate)
            );
            setDetailTab(dayTrades.length > 0 ? 'trades' : 'positions');
          }
        }
      } catch (err) {
        // keep polling; surface on next user action
      }
    }, 1500);
    return () => clearInterval(timer);
  }, [advance, sessionId, load]);

  const advanceInFlight = advance && ['QUEUED', 'RUNNING'].includes(advance.status);
  const catchUpInFlight = catchUpJob && ['QUEUED', 'RUNNING'].includes(catchUpJob.status);
  // 刷新后临时 advance 为空，但推进历史已持久化；结果卡与当日诊断都应以最新持久记录为准。
  const displayedAdvance = useMemo(
    () => resolveDisplayedAdvance(advance, advanceHistory),
    [advance, advanceHistory]
  );
  const nextTradeDate = useMemo(() => resolveNextTradeDate(session), [session]);
  // 推进写操作仅在后端判定 READY 时可用；其余状态（含日历不可用）禁用并给出提示。
  const canAdvance = session?.nextTradeDateStatus === 'READY';
  /**
   * 给「推进到最新」弹窗的提示信息。
   *
   * <p>天数用时间轴里的真实交易日算，不用自然日估算：自然日会把周末与法定节假日
   * 算进去，弹窗说「约 20 个交易日」而实际只有 3 天，用户点完发现只跑了一点。</p>
   *
   * <p>时间轴是后端按交易日历返回的，其中 state 为 future 的天数就是还要推进的交易日数。
   * 时间轴不可用时退回自然日估算，至少给出一个大致范围。</p>
   */
  const catchUpPreview = useMemo(() => {
    const from = nextTradeDate;
    const latest = resolveLatestComplete(session);
    if (!from || !latest || from > latest) {
      return { from, to: latest, days: 0 };
    }
    // 起始日本身就是要推进的第一天，必须计入；
    // 但时间轴可能从更早的日期开始，所以这里用「>= from」而不是取全部 future。
    const futureDays = (timeline?.days || []).filter((day) => (
      day?.state === 'future' && day.date >= from && day.date <= latest
    ));
    if (futureDays.length) {
      return {
        from,
        to: latest,
        days: futureDays.length,
        lastDate: futureDays[futureDays.length - 1].date
      };
    }
    // 时间轴还没加载或不可用：退回自然日估算，标注为估算值。
    let days = 0;
    let cursor = from;
    let to = from;
    while (cursor <= latest && days < 250) {
      days += 1;
      to = cursor;
      cursor = new Date(`${cursor}T00:00:00Z`);
      cursor.setUTCDate(cursor.getUTCDate() + 1);
      cursor = cursor.toISOString().slice(0, 10);
    }
    return { from, to, days, estimated: true };
  }, [session, nextTradeDate, timeline]);
  // 本次推进被风控拒绝的委托：成功推进却 0 成交时，要能区分「策略无信号」与「被风控拒绝」。
  const currentAdvanceRejections = useMemo(() => riskEvents.filter((event) => (
    event.advanceId === displayedAdvance?.id
    && String(event.message || '').startsWith(ORDER_REJECTED_PREFIX)
  )), [displayedAdvance?.id, riskEvents]);
  const cashDelta = useMemo(() => {
    if (cashBeforeAdvance == null || session?.cash == null) return null;
    if (!advance || advance.status !== 'SUCCEEDED') return null;
    return Number(session.cash) - Number(cashBeforeAdvance);
  }, [cashBeforeAdvance, session, advance]);
  /**
   * 选中交易日的净值点：账户快照与当日诊断都取这一天的口径，不取最新值。
   *
   * <p><b>口径约束</b>：只认会话**实际推进到**的日期。账本里可能残留未成功推进的
   * 净值点（例如推进失败但权益点已写入），这些点不属于会话真实状态，
   * 若直接取用会让「账户快照」与「已推进至」自相矛盾。
   * 因此这里以 session.asofDate 为上界，且必须与 advanceHistory 里 SUCCEEDED 的日期对上。</p>
   *
   * <p>initialCapital 补进来用于算累计收益（净值点本身不带初始资金）。</p>
   */
  const selectedEquity = useMemo(() => {
    const asof = session?.asofDate;
    if (!selectedTradeDate || (asof && selectedTradeDate > asof)) return null;
    const succeeded = advanceHistory.some(
      (row) => row.tradeDate === selectedTradeDate && row.status === 'SUCCEEDED'
    );
    if (!succeeded) return null;
    const point = equityCurve.find((row) => row.tradeDate === selectedTradeDate);
    return point ? { ...point, initialCapital: session?.initialCapital } : null;
  }, [equityCurve, selectedTradeDate, session?.asofDate, session?.initialCapital, advanceHistory]);
  const selectedAdvance = useMemo(() => advanceHistory
    .filter((row) => row.tradeDate === selectedTradeDate)
    .reduce((latest, row) => selectLatestAdvanceForDate(latest, row), null),
    [advanceHistory, selectedTradeDate]);
  // 点曲线选日期：处理器身份必须固定。onEvents 每次渲染换一个对象，echarts-for-react
  // 会重新绑定事件、连带重建图表，推进轮询每 1.5 秒就把用户的 dataZoom 缩放重置一次。
  // 用 ref 取最新的权益点，处理器本身用空依赖钉死。

  // 回测段与实盘段的接续结果：曲线、KPI 标注与说明文案共用同一份口径。
  // 推进记录与净值点按交易日索引，供曲线悬停浮层查询。
  // 必须定义在依赖它们的 useMemo 之前，否则会触发 TDZ 错误。
  const advanceByDate = useMemo(() => {
    const map = new Map();
    for (const row of advanceHistory || []) {
      if (row?.tradeDate) {
        const date = dayKey(row.tradeDate);
        map.set(date, selectLatestAdvanceForDate(map.get(date), row));
      }
    }
    return map;
  }, [advanceHistory]);
  const equityByDate = useMemo(() => {
    const map = new Map();
    for (const point of equityCurve || []) {
      if (point?.tradeDate) map.set(dayKey(point.tradeDate), point);
    }
    return map;
  }, [equityCurve]);

  const mergedEquity = useMemo(
    () => mergeBacktestAndSimEquity(backtestEquity, equityCurve, session?.initialCapital),
    [backtestEquity, equityCurve, session?.initialCapital]
  );
  const equityChained = mergedEquity.chained;
  const benchmarkName = session?.benchmark || '沪深300';
  const benchmarkEquity = useMemo(() => buildBenchmarkEquity(
    backtestResult?.series?.benchmarkCurve,
    equityCurve,
    mergedEquity.points[0]?.totalValue,
    mergedEquity.backtestCount > 0
      ? mergedEquity.points[mergedEquity.backtestCount - 1]?.totalValue
      : mergedEquity.points[0]?.totalValue,
    mergedEquity.backtestCount > 0
      ? mergedEquity.points[mergedEquity.backtestCount - 1]?.date
      : null
  ), [backtestResult, equityCurve, mergedEquity]);
  // 曲线是「回测段 + 实盘段」拼接后的结果，点选要按拼接后的点反查日期，
  // 直接拿实盘数组的 dataIndex 会错位（实盘点从回测段长度之后才开始）。
  const mergedEquityRef = useRef([]);
  mergedEquityRef.current = mergedEquity.points;
  const equityChartEvents = useMemo(() => ({
    click: (event) => {
      // time 轴下 series data 是 [时间戳, 金额] 二元组，dataIndex 对应拼接后的轴序列，
      // 不能直接拿去索引 points（待推进日会让两者错位）。按轴上的日期反查。
      const raw = event?.data ?? event?.value;
      const point = Array.isArray(raw)
        ? mergedEquityRef.current.find((row) => Date.parse(row.date) === raw[0])
        : null;
      if (point?.date) setSelectedTradeDate(point.date);
    }
  }), []);

  // 回测与实盘的表现对比：超额收益需要同期基准，否则绝对收益会误导。
  const comparison = useMemo(() => {
    if (!backtestResult?.series?.equityCurve?.length || !equityCurve.length) return null;
    const backtestPoints = {
      ...backtestResult.series,
      equityCurve: backtestResult.series.equityCurve
    };
    return buildComparison(backtestPoints, equityCurve, session?.initialCapital);
  }, [backtestResult, equityCurve, session?.initialCapital]);

  const equityOption = useMemo(() => {
    // 回测段与实盘段接成一条连续曲线：数值口径见 mergeBacktestAndSimEquity。
    const merged = mergedEquity;
    const points = merged.points;
    // 待推进日还没有净值点，但要让区间在 X 轴上占位，否则 markArea 无处落。
    // 这里只补进起止两个交易日：补全部会让轴上多出上百个空类目，
    // 把真正有数据的区间挤扁。
    const pendingDates = pendingRange ? [pendingRange.start, pendingRange.end] : [];
    const dates = [...points.map((point) => point.date)];
    for (const date of pendingDates) {
      if (!dates.includes(date)) dates.push(date);
    }
    dates.sort();
    // X 轴用时间轴而不是类目轴：待推进区间有 175 个交易日，若只用首尾两点占位，
    // 区间会被压成极窄的一条，看不出「还剩多少」。用 time 轴让真实日期决定宽度。
    const axisDates = dates;
    const backtestCount = merged.backtestCount;
    // 回测段的分界日：回测最后一个点的那天。实盘段从它之后开始。
    const backtestEndDate = backtestCount > 0 ? points[backtestCount - 1]?.date : null;
    // 索引都按补齐后的 dates 算：待推进日被加进 X 轴后，points 的下标不再等于轴下标。
    const selectedIndex = selectedTradeDate ? dates.indexOf(selectedTradeDate) : -1;
    const lastIndex = points.length - 1;
    // 回测段用中性灰蓝、实盘段用深蓝，两段接续但能分辨来源。
    const backtestColor = chartBaselineColor();
    const benchmarkSeries = chartSeries.benchmark
      ? buildBenchmarkSeries(dates, benchmarkEquity, benchmarkName, backtestColor)
      : null;

    // 实盘段：逐日一个点会在推进几十天后变成一片珠子，这里不画常驻标记，
    // 只保留「当前查看日」与「最新日」两个点，其余靠折线表达。
    const simSeriesData = dates.map((date) => {
      const point = points.find((row) => row.date === date);
      if (!point) return null;
      if (backtestEndDate && point.date <= backtestEndDate) return null;
      return [Date.parse(date), point.totalValue];
    });

    return {
      animation: false,
      // 净值线固定深蓝（--hx-chart-equity），不随涨跌变色：曲线与涨跌数字是两种语义。
      // echarts 画在 canvas 上读不到 CSS 变量，这里从令牌取计算值。
      color: [chartEquityColor(), backtestColor],
      grid: { left: 66, right: 24, top: 24, bottom: 64 },
      legend: {
        show: true,
        top: 0,
        right: 0,
        itemWidth: 18,
        itemHeight: 2,
        textStyle: { color: chartMutedColor(), fontSize: 12 },
        data: [
          ...(backtestCount && chartSeries.backtest ? ['回测段', '虚拟实盘'] : ['虚拟实盘']),
          ...(benchmarkSeries ? [benchmarkName] : [])
        ]
      },
      tooltip: {
        trigger: 'axis',
        // 悬停浮层里给出当天全部信息（权益、收益、推进状态与成交笔数），
        // 取代原先那条纵向推进历史列表。
        formatter: (params) => buildEquityTooltip(params, advanceByDate, equityByDate)
      },
      xAxis: { type: 'time', boundaryGap: false, min: axisDates[0], max: axisDates[axisDates.length - 1] },
      yAxis: { type: 'value', scale: true, axisLabel: { formatter: (value) => Number(value).toLocaleString('zh-CN') } },
      dataZoom: [{ type: 'inside' }, { type: 'slider', height: 18, bottom: 12 }],
      series: [
        // 回测段：中性灰蓝参考线，无面积、不画点，只说明「这是回测」。
        chartSeries.backtest ? {
          name: backtestCount ? '回测段' : '总权益',
          type: 'line',
          smooth: false,
          showSymbol: false,
          lineStyle: { width: 2, color: backtestColor },
          itemStyle: { color: backtestColor },
          areaStyle: { opacity: 0 },
          data: dates.map((date) => {
            const point = points.find((row) => row.date === date);
            if (!point) return null;
            // 不能用 dates 的下标判断是否属于回测段：dates 里混入了待推进占位日，
            // 下标与「回测点数」不是同一个坐标系。改用回测末日这个真实分界。
            if (point.date > backtestEndDate) return null;
            return [Date.parse(date), point.totalValue];
          }),
          // 段交界处标出接续点：回测末值即实盘起点，两者是同一个点。
          markPoint: backtestCount && backtestCount < points.length ? {
            silent: true,
            symbol: 'circle',
            symbolSize: 8,
            itemStyle: { color: chartSurfaceColor(), borderColor: chartEquityColor(), borderWidth: 2 },
            label: { show: false },
            data: [{ coord: [Date.parse(points[backtestCount - 1].date), points[backtestCount - 1]?.totalValue] }]
          } : undefined
        } : null,
        // 实盘段：深蓝 + 浅面积，只有选中日与最新日带点。
        {
          name: '虚拟实盘',
          type: 'line',
          smooth: false,
          showSymbol: false,
          symbolSize: 8,
          lineStyle: { width: 2, color: chartEquityColor() },
          itemStyle: { color: chartEquityColor(), borderColor: chartSurfaceColor(), borderWidth: 2 },
          areaStyle: { opacity: 0.08 },
          data: simSeriesData,
          // 最新日：推进后自动出现的终点，标出来才知道曲线推进到哪。
          markPoint: lastIndex >= backtestCount ? {
            silent: true,
            symbol: 'circle',
            symbolSize: 8,
            itemStyle: { color: chartSurfaceColor(), borderColor: chartEquityColor(), borderWidth: 2 },
            label: { show: false },
            data: [{ coord: [Date.parse(points[lastIndex].date), points[lastIndex]?.totalValue] }]
          } : undefined,
          // 选中日高亮：竖线 + 放大标记点，与时间轴的当前查看日对应。
          markLine: selectedIndex >= 0 ? {
            silent: true,
            symbol: 'none',
            label: { show: false },
            lineStyle: { color: chartBrandColor(), width: 1, type: 'dashed' },
            data: [{ xAxis: Date.parse(selectedTradeDate) }]
          } : undefined,
          // 待推进区间：行情已就绪但还没算的交易日。
          // 用竖向色带标出「还没推进到这里」，不画折线也不插值——
          // 没有净值点的日子画成曲线会让人误以为那天的收益已知。
          markArea: pendingRange ? {
            silent: true,
            itemStyle: { color: chartPendingColor(), opacity: 0.14 },
            label: {
              show: true,
              position: 'insideTop',
              distance: 10,
              color: chartPendingColor(),
              fontSize: 11,
              formatter: `待推进 ${pendingRange.days} 天`
            },
            data: [[
              { xAxis: Date.parse(pendingRange.start) },
              { xAxis: Date.parse(pendingRange.end) }
            ]]
          } : undefined
        },
        ...(benchmarkSeries ? [benchmarkSeries] : [])
      ]
    };
  }, [mergedEquity, selectedTradeDate, pendingRange, benchmarkEquity, benchmarkName, chartSeries]);

  const runAction = async (label, action, { trackCash = false } = {}) => {
    setActionLoading(true);
    if (trackCash) {
      setCashBeforeAdvance(session?.cash ?? null);
    }
    try {
      const next = await action();
      if (next?.id && next.status && !next.tradeDate && !next.advances) {
        setSession(next);
      }
      if (next?.tradeDate) {
        setAdvance(next);
      } else if (Array.isArray(next?.advances) && next.advances.length > 0) {
        setAdvance(next.advances[next.advances.length - 1]);
      }
      message.success(label);
      await load();
      return next;
    } catch (err) {
      message.error(err?.message || `${label}失败`);
      return null;
    } finally {
      setActionLoading(false);
    }
  };

  const confirmStop = () => {
    Modal.confirm({
      title: '确认停止该模拟会话？',
      content: '停止后日期不再前进，且不可从本页撤销。',
      okText: '确认停止',
      okButtonProps: { danger: true },
      cancelText: '取消',
      onOk: () => runAction('已停止', () => typedSimulatorClient.stopSession(sessionId, false))
    });
  };

  const confirmCatchUp = () => {
    if (!catchUpPreview.days) {
      message.info('已推进到最新可用交易日，无需再推进');
      return;
    }
    Modal.confirm({
      title: '推进到最新',
      // 下一交易日与天数都由服务端按真实交易日历给出；不再有「单次最多 20 日」的限制。
      content: `预计从 ${catchUpPreview.from || '下一交易日'} 起推进到 ${catchUpPreview.to || '最新可用日'}（${catchUpPreview.days} 个交易日，由服务端按交易日历计算）。`,
      okText: '开始推进',
      cancelText: '取消',
      onOk: () => runAction('已提交推进到最新', async () => {
        // 不传 maxDays：上限由服务端决定（覆盖到数据集最新就绪交易日），
        // 前端再写死一个数字只会让人误以为仍有单次上限。
        const accepted = await typedSimulatorClient.createCatchUpJob(sessionId);
        window.localStorage.setItem(`simulator-catch-up-job:${sessionId}`, accepted.jobId);
        setCatchUpJob(accepted);
        try {
          const job = await typedSimulatorClient.getCatchUpJob(sessionId, accepted.jobId);
          setCatchUpJob(job);
          return job;
        } catch (err) {
          return accepted;
        }
      })
    });
  };

  const startAndAdvance = async () => {
    setActionLoading(true);
    setCashBeforeAdvance(session?.cash ?? null);
    try {
      const started = await typedSimulatorClient.startSession(sessionId);
      setSession(started);
      const next = await typedSimulatorClient.createAdvance(sessionId, {});
      setAdvance(next);
      message.success('已启动并提交推进');
      await load();
      return next;
    } catch (err) {
      message.error(err?.message || '启动并推进失败');
      await load();
      return null;
    } finally {
      setActionLoading(false);
    }
  };

  if (loading && !session) return <Card loading title="模拟会话" />;
  if (error && !session) {
    return <Card title="模拟会话"><Alert type="error" showIcon message={error} action={<Button onClick={load}>重试</Button>} /></Card>;
  }

  const title = session?.sourceStrategyName || '未命名策略';
  const strategyRange = formatDateRange(session?.sourceDateRange || {});

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Space wrap style={{ justifyContent: 'space-between', width: '100%' }}>
        <Space wrap>
          <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/sim')}>返回列表</Button>
          <div>
            <Title level={3} style={{ margin: 0 }}>{title}</Title>
            <Text type="secondary" style={{ fontSize: 12 }}>
              {/* 区间缺失时单独渲染占位符，别和后面的 id 拼成一段文本 */}
              {strategyRange ? <span>{strategyRange}</span> : <span>—</span>}
              {' · '}
              <code>{session?.id}</code>
            </Text>
          </div>
          <StatusTag status={session?.status} />
        </Space>
        <Space wrap>
          {session?.status === 'CREATED' || session?.status === 'PAUSED' ? (
            <Button
              icon={<PlayCircleOutlined />}
              loading={actionLoading}
              onClick={() => runAction('已启动', () => typedSimulatorClient.startSession(sessionId))}
            >
              仅启动
            </Button>
          ) : null}
          {session?.status === 'RUNNING' ? (
            <Button icon={<PauseCircleOutlined />} loading={actionLoading}
              onClick={() => runAction('已暂停', () => typedSimulatorClient.pauseSession(sessionId))}>暂停</Button>
          ) : null}
          {session?.status !== 'STOPPED' ? (
            <Button danger icon={<StopOutlined />} loading={actionLoading} onClick={confirmStop}>停止</Button>
          ) : null}
          <Button icon={<ReloadOutlined />} onClick={load} loading={loading}>刷新</Button>
        </Space>
      </Space>
      {/* 水位状态条：把「推进到哪了、下一步做什么」放在最上面一行，
          不再单独占一张卡——它和标题、按钮是同一件事。 */}
      <div className="sim-status-bar">
        <div className="sim-status-item">
          <span className="sim-status-label">已推进至</span>
          <span className="sim-status-value">{session?.asofDate || '尚未推进'}</span>
        </div>
        <div className="sim-status-item">
          <span className="sim-status-label">下一交易日</span>
          <span className="sim-status-value">
            {nextTradeDate || '—'}
            {!session?.asofDate && session?.startDate ? '（首次推进）' : ''}
            {session?.nextTradeDateStatus && session.nextTradeDateStatus !== 'READY'
              ? `（${nextTradeDateStatusLabel(session.nextTradeDateStatus)}）` : ''}
          </span>
        </div>
        <div className="sim-status-item">
          <span className="sim-status-label">模拟开始日</span>
          <span className="sim-status-value">{session?.startDate || '—'}</span>
        </div>
        <div className="sim-status-item">
          <span className="sim-status-label">现金</span>
          <span className="sim-status-value">{money(session?.cash)}</span>
        </div>
        {catchUpJob ? (
          <div className="sim-status-item">
            <span className="sim-status-label">追赶进度</span>
            <span className="sim-status-value">
              已完成 {catchUpJob.completedDays}/{catchUpJob.requestedDays} 日
            </span>
            {catchUpJob.currentTradeDate ? (
              <span className="sim-status-label">
                当前交易日 {catchUpJob.currentTradeDate}
              </span>
            ) : null}
            {catchUpJob.stopReason ? (
              <span className="sim-status-label">
                停止原因 {catchUpJob.stopReason}
              </span>
            ) : null}
            {catchUpJob.status === 'FAILED' && session?.status === 'RUNNING' ? (
              <Button size="small" loading={actionLoading} onClick={confirmCatchUp}>重试追赶</Button>
            ) : null}
          </div>
        ) : null}
        <div className="sim-status-actions">
          {advanceInFlight ? <Tag color="processing">正在推进 {advance.tradeDate}…</Tag> : null}
          {session?.status === 'RUNNING' ? (
            <>
              <Button
                type="primary"
                icon={<StepForwardOutlined />}
                loading={actionLoading}
                disabled={advanceInFlight || catchUpInFlight || !canAdvance}
                onClick={() => runAction(
                  '已提交推进',
                  () => typedSimulatorClient.createAdvance(sessionId, {}),
                  { trackCash: true }
                )}
              >
                推进一天
              </Button>
              <Button
                loading={actionLoading}
                disabled={advanceInFlight || catchUpInFlight || !canAdvance}
                onClick={confirmCatchUp}
              >
                推进到最新
              </Button>
            </>
          ) : session?.status === 'CREATED' || session?.status === 'PAUSED' ? (
            <>
              <Text type="secondary">
                {session?.status === 'CREATED'
                  ? '先启动，再推进第一天；也可一键完成两步。'
                  : '会话已暂停。点「启动并推进一天」可恢复并推进。'}
              </Text>
              <Button
                type="primary"
                icon={<StepForwardOutlined />}
                loading={actionLoading}
                onClick={startAndAdvance}
              >
                启动并推进一天
              </Button>
            </>
          ) : null}
        </div>
      </div>
      {/* 失败推进是恢复路径：单独提示并给出重试 */}
      {displayedAdvance?.status === 'FAILED' ? (
        <Alert
          type="error"
          showIcon
          message={`推进失败：${displayedAdvance.errorCode || '未知错误'}`}
          description={advanceErrorText(displayedAdvance) || '请刷新后重试'}
          action={session?.status === 'RUNNING' ? (
            <Button
              loading={actionLoading}
              onClick={() => runAction(
                displayedAdvance.errorCode === 'DATASET_NOT_READY' ? '已提交继续推进' : '已重新提交推进',
                () => typedSimulatorClient.createAdvance(sessionId, {}),
                { trackCash: true }
              )}
            >
              {displayedAdvance.errorCode === 'DATASET_NOT_READY' ? '继续推进到下一交易日' : '重试这一天'}
            </Button>
          ) : null}
        />
      ) : null}
      {currentAdvanceRejections.length > 0 ? (
        <Alert type="warning" showIcon message="当日有委托但无成交，请查看风控事件" />
      ) : null}
      <Text type="secondary">模拟不等于真实交易 · 纸面撮合，不接券商</Text>
      {error && <Alert type="error" showIcon message={error} />}

      {/* 主区：一张权益曲线 + 四个核心数字。次要信息（诊断、历史对比）下沉到下方。 */}
      <Card
        className="sim-primary-panel"
        styles={{ body: { padding: 0 } }}
        title={null}
      >
        {/* 曲线工具栏：线可开关，口径可切换 */}
        <div className="sim-chart-toolbar">
          <Space wrap size={8}>
            <span className="sim-chart-chip is-on" data-testid="chart-toggle-equity">权益曲线</span>
            <button
              type="button"
              className={`sim-chart-chip${chartSeries.benchmark ? ' is-on' : ''}`}
              data-testid="chart-toggle-benchmark"
              onClick={() => setChartToggles((prev) => ({ ...prev, benchmark: !prev.benchmark }))}
            >
              {benchmarkName}
            </button>
            <button
              type="button"
              className={`sim-chart-chip${chartSeries.backtest ? ' is-on' : ''}`}
              data-testid="chart-toggle-backtest"
              onClick={() => setChartToggles((prev) => ({ ...prev, backtest: !prev.backtest }))}
            >
              回测段
            </button>
          </Space>
          <Text type="secondary" style={{ fontSize: 12 }}>
            {selectedTradeDate ? `截至 ${selectedTradeDate} 收盘` : `截至 ${session?.asofDate || '—'} 收盘`}
          </Text>
        </div>
        {equityCurve.length || backtestEquity.length ? (
          <ReactECharts
            option={equityOption}
            style={{ height: 300, width: '100%' }}
            onEvents={equityChartEvents}
          />
        ) : (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无完整估值的权益点" />
        )}
        {selectedAdvance?.status === 'FAILED' ? (
          <div className="sim-chart-note is-error">
            该日推进失败，账户未更新：{advanceErrorText(selectedAdvance)}
          </div>
        ) : selectedAdvance?.status === 'SUCCEEDED' && !selectedEquity ? (
          <div className="sim-chart-note is-warning">该日缺少完整收盘估值，未生成权益点</div>
        ) : null}
        {/* 数字行：主图正下方，只留四个决策必需的数 */}
        {/*
         * 两个折叠标题并排成一行，展开的面板各自全宽。
         * 面板若放进 details 里，会被并排容器按标题宽度收窄，
         * 右侧留下大片空白——所以标题与面板分开渲染。
         */}
        <div className="sim-fold-row">
          <button
            type="button"
            className="sim-fold-trigger"
            aria-expanded={historyOpen}
            onClick={() => {
              const next = !historyOpen;
              setHistoryOpen(next);
              if (next) {
                setCompareOpen(false);
                if (compareFoldRef.current) compareFoldRef.current.open = false;
              }
            }}
          >
            <span className="sim-fold-arrow" aria-hidden="true">{historyOpen ? '▾' : '▸'}</span>
            历史收益
          </button>
          {comparison ? (
            <button
              type="button"
              className="sim-fold-trigger"
              aria-expanded={compareOpen}
              onClick={() => {
                const next = !compareOpen;
                setCompareOpen(next);
                if (compareFoldRef.current) compareFoldRef.current.open = next;
                if (next) setHistoryOpen(false);
              }}
            >
              <span className="sim-fold-arrow" aria-hidden="true">{compareOpen ? '▾' : '▸'}</span>
              策略表现对比（回测 vs 虚拟实盘）
            </button>
          ) : null}
        </div>

        {historyOpen ? (
          <SimulatorHistoryReturns points={equityCurve} benchmarkName={benchmarkName} />
        ) : null}

        {comparison && compareOpen ? (
          <div className="sim-compare-panel">
            <SimulatorComparison
              comparison={comparison}
              simulatorTradeCount={trades.length}
              backtestTradeCount={backtestResult?.summary?.tradeCount ?? null}
              benchmarkName={benchmarkName}
            />
          </div>
        ) : null}
        <AccountStatStrip
          equityPoint={selectedEquity}
          positions={positions}
          trades={trades}
          comparison={comparison}
          benchmarkName={benchmarkName}
        />
      </Card>

      {/* 下部两栏：时间轴 + 明细 */}
      <div className="sim-lower-row">
        <Card
          title="交易日时间轴"
          className="sim-lower-timeline"
          extra={selectedTradeDate ? <Text type="secondary">查看 {selectedTradeDate}</Text> : null}
        >
          <SimulatorTimeline
            days={timeline?.days || []}
            selectedDate={selectedTradeDate}
            unavailable={timelineUnavailable}
            emptyHint="暂无交易日数据"
            onSelect={(date) => setSelectedTradeDate(date)}
          />
          <DayDiagnosis
            tradeDate={selectedTradeDate}
            equityPoint={selectedEquity}
            trades={trades}
            positions={positions}
            riskEvents={riskEvents}
            advanceSummary={displayedAdvance?.resultSummary}
            sessionStatus={session?.status}
            benchmarkName={benchmarkName}
          />
        </Card>

        <Card className="sim-lower-detail">
          <Tabs
            activeKey={detailTab}
          onChange={setDetailTab}
          items={[
            {
              key: 'positions',
              label: `持仓 (${positions.length})`,
              children: (
                <Table
                  rowKey={(row) => row.symbol}
                  size="small"
                  pagination={false}
                  dataSource={positions}
                  // 合计行：总市值与总浮动盈亏不用自己心算，
                  // 右栏底部原本有三百多像素空白，这行把结论补上而不是留白。
                  summary={(rows) => {
                    if (!rows.length) return null;
                    const totalMarketValue = rows.reduce(
                      (sum, row) => sum + (Number(row.marketValue) || 0), 0
                    );
                    const totalUnrealized = rows.reduce(
                      (sum, row) => {
                        if (row.marketPrice == null) return sum;
                        return sum + ((Number(row.marketPrice) - Number(row.avgCost)) * Number(row.quantity));
                      },
                      0
                    );
                    return (
                      <AntTable.Summary fixed>
                        <AntTable.Summary.Row className="sim-position-total">
                          <AntTable.Summary.Cell index={0}><strong>合计</strong></AntTable.Summary.Cell>
                          <AntTable.Summary.Cell index={1} align="right">
                            {rows.length} 只
                          </AntTable.Summary.Cell>
                          <AntTable.Summary.Cell index={2} align="right">—</AntTable.Summary.Cell>
                          <AntTable.Summary.Cell index={3} align="right">—</AntTable.Summary.Cell>
                          <AntTable.Summary.Cell index={4} align="right">
                            {money(totalMarketValue)}
                          </AntTable.Summary.Cell>
                          <AntTable.Summary.Cell index={5} align="right">
                            <div className="sim-position-pnl">
                              <DirectionText value={totalUnrealized}>
                                {moneyDelta(totalUnrealized) ?? '--'}
                              </DirectionText>
                            </div>
                          </AntTable.Summary.Cell>
                        </AntTable.Summary.Row>
                      </AntTable.Summary>
                    );
                  }}
                  locale={{
                    emptyText: session?.asofDate ? '已推进但暂无持仓' : '尚未推进，暂无持仓'
                  }}
                  columns={[
                    { title: '标的', dataIndex: 'symbol' },
                    { title: '数量', dataIndex: 'quantity', align: 'right', render: (value) => money(value, 0) },
                    { title: '成本', dataIndex: 'avgCost', align: 'right', render: money },
                    {
                      title: '现价',
                      dataIndex: 'marketPrice',
                      align: 'right',
                      render: (value) => value == null ? <Text type="warning">缺行情价</Text> : money(value)
                    },
                    {
                      title: '市值',
                      dataIndex: 'marketValue',
                      align: 'right',
                      render: (value) => value == null ? <Text type="warning">估值缺失</Text> : money(value)
                    },
                    {
                      // 浮动盈亏 = (现价 - 成本) × 数量；缺现价时无法自证，显示 -- 而不是 0。
                      title: '浮动盈亏',
                      key: 'unrealized',
                      align: 'right',
                      render: (_, row) => {
                        if (row.marketPrice == null) return <Text type="secondary">--</Text>;
                        const pnl = (Number(row.marketPrice) - Number(row.avgCost)) * Number(row.quantity);
                        const ratio = Number(row.avgCost) > 0
                          ? (Number(row.marketPrice) - Number(row.avgCost)) / Number(row.avgCost)
                          : null;
                        return (
                          <div className="sim-position-pnl">
                            <DirectionText value={pnl}>{moneyDelta(pnl) ?? '--'}</DirectionText>
                            {ratio != null ? (
                              <DirectionText value={pnl} className="sim-position-pnl-rate">
                                {moneyPercent(ratio, { signed: true })}
                              </DirectionText>
                            ) : null}
                          </div>
                        );
                      }
                    }
                  ]}
                />
              )
            },
            {
              key: 'trades',
              label: `成交 (${trades.length})`,
              children: (
                <Table
                  rowKey={(row) => row.id}
                  size="small"
                  pagination={false}
                  dataSource={trades}
                  locale={{
                    emptyText: session?.asofDate ? '已推进但暂无成交' : '尚未推进，暂无成交'
                  }}
                  columns={[
                    { title: '交易日', dataIndex: 'tradeDate', render: (value, row) => value || dayKey(row.executedAt) || '—' },
                    { title: '标的', dataIndex: 'symbol' },
                    {
                      // 买入红、卖出绿，与时间轴球色同一口径。
                      title: '方向',
                      dataIndex: 'side',
                      render: (value) => (
                        <DirectionText value={value === 'buy' ? 1 : -1}>
                          {value === 'buy' ? '买入' : value === 'sell' ? '卖出' : value || '—'}
                        </DirectionText>
                      )
                    },
                    { title: '数量', dataIndex: 'quantity', align: 'right', render: (value) => money(value, 0) },
                    { title: '价格', dataIndex: 'price', align: 'right', render: money },
                    {
                      title: '佣金',
                      dataIndex: 'commission',
                      align: 'right',
                      render: (value) => value == null ? <Text type="secondary">--</Text> : money(value)
                    },
                    {
                      // 印花税只有卖出才收，买入为 null，不是 0。
                      title: '印花税',
                      dataIndex: 'tax',
                      align: 'right',
                      render: (value) => value == null ? <Text type="secondary">--</Text> : money(value)
                    },
                    {
                      title: '过户费',
                      dataIndex: 'transferFee',
                      align: 'right',
                      render: (value) => value == null ? <Text type="secondary">--</Text> : money(value)
                    }
                  ]}
                />
              )
            },
            {
              key: 'risk',
              label: `风控 (${riskEvents.length})`,
              children: (
                <Table
                  rowKey={(row) => row.id}
                  size="small"
                  pagination={false}
                  dataSource={riskEvents}
                  locale={{ emptyText: '暂无事件' }}
                  columns={[
                    {
                      // 级别用状态色标签：状态色只用于状态，不与方向色混用。
                      title: '级别',
                      dataIndex: 'severity',
                      width: 110,
                      render: (value) => {
                        const severity = String(value || '').toUpperCase();
                        const color = severity === 'ERROR' || severity === 'CRITICAL'
                          ? 'error'
                          : severity === 'WARN' || severity === 'WARNING'
                            ? 'warning'
                            : 'default';
                        return <Tag color={color}>{severity || 'INFO'}</Tag>;
                      }
                    },
                    { title: '内容', dataIndex: 'message' },
                    { title: '时间', dataIndex: 'createdAt', render: (value) => value ? String(value).replace('T', ' ').slice(0, 19) : '—' }
                  ]}
                />
              )
            }
          ]}
          />
        </Card>
      </div>
    </Space>
  );
}
