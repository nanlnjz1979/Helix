import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Card, DatePicker, Descriptions, Input, Select, Space, Spin, Tabs, Tag, Tooltip, Typography } from 'antd';
import { CloseOutlined } from '@ant-design/icons';import Table from '../components/SkeletonTable';
import dayjs from 'dayjs';
import { ArrowDownOutlined, ArrowLeftOutlined, ArrowUpOutlined, DownloadOutlined, DoubleLeftOutlined, DoubleRightOutlined, LeftOutlined, ReloadOutlined, RightOutlined } from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import * as echarts from 'echarts';
import ReactECharts, { type EChartsReactProps } from 'echarts-for-react';
import type { EChartsType } from 'echarts';
import { useNavigate, useParams } from 'react-router-dom';
import useThemePreference from '../theme/useThemePreference';
import './backtestResult.css';
import {
  BillingPending,
  QualityPersisting,
  ReportGenerating,
  TradeQuery,
  typedBacktestClient,
  type BacktestResult
} from '../services/typedHelixApi';
import type { components } from '../generated/helix-api';

const { Text } = Typography;

type CandleTooltipPoint = { name?: string; data?: number[] | { value?: number[] } };

type ResponsiveEChartsProps = EChartsReactProps & { syncGroup?: string };

function ResponsiveECharts({ syncGroup, onChartReady, ...props }: ResponsiveEChartsProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const chartRef = useRef<ReactECharts>(null);

  const handleChartReady = useCallback((chart: EChartsType) => {
    if (syncGroup) chart.group = syncGroup;
    onChartReady?.(chart);
  }, [onChartReady, syncGroup]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container || typeof ResizeObserver === 'undefined') return;

    // echarts-for-react skips its first resize callback, so catch size changes during initialization.
    const observer = new ResizeObserver(() => {
      const chart = chartRef.current?.getEchartsInstance();
      if (!chart) return;
      if (chart.getWidth() !== container.clientWidth || chart.getHeight() !== container.clientHeight) {
        chart.resize();
      }
    });
    observer.observe(container);
    return () => observer.disconnect();
  }, []);

  return (
    <div ref={containerRef} data-chart-group={syncGroup} style={{ width: '100%', height: '100%' }}>
      <ReactECharts ref={chartRef} {...props} onChartReady={handleChartReady} style={{ ...props.style, height: '100%' }} />
    </div>
  );
}

function candleTooltipValues(data: CandleTooltipPoint['data']): number[] {
  if (Array.isArray(data)) return data;
  if (data && Array.isArray(data.value)) return data.value;
  return [];
}

export function formatReturnPercent(value: number): string {
  const percentage = Number(value) * 100;
  if (!Number.isFinite(percentage)) return '--';
  return `${Number(percentage.toFixed(2))}%`;
}

export function formatReturnCandleTooltip(params: CandleTooltipPoint | CandleTooltipPoint[]) {
  const point = Array.isArray(params) ? params[0] : params;
  const values = candleTooltipValues(point?.data);
  // Category axis candlesticks arrive as [index, open, close, low, high].
  const offset = values.length > 4 ? 1 : 0;
  return [
    point?.name || '',
    `开 ${formatReturnPercent(values[offset] ?? 0)}`,
    `收 ${formatReturnPercent(values[offset + 1] ?? 0)}`,
    `低 ${formatReturnPercent(values[offset + 2] ?? 0)}`,
    `高 ${formatReturnPercent(values[offset + 3] ?? 0)}`
  ].join('<br/>');
}

type BacktestStatus = components['schemas']['Backtest']['status'];
type ResultSummary = Partial<Pick<
  BacktestResult['summary'],
  'endValue' | 'totalPnl' | 'totalReturn' | 'maxDrawdown' | 'tradeCount' | 'annualizedReturn' | 'annualizedVolatility' | 'sharpeRatio' | 'sortinoRatio' | 'benchmarkReturn' | 'excessReturn' | 'calmarRatio' | 'omegaRatio' | 'downsideRisk' | 'tailRatio' | 'historicalVaR' | 'historicalCvar' | 'returnStability' | 'alpha' | 'beta' | 'excessSharpe' | 'upCapture' | 'downCapture' | 'upDownCapture'
>>;
type ResultCurvePoint = {
  date: string;
  normalizedValue?: number | null;
  marketValue?: number | null;
};
type ReturnCandle = {
  date: string;
  open: number;
  high: number;
  low: number;
  close: number;
};
type ResultWarning = {
  code?: string;
  message?: string;
  severity?: string;
};
type ResultRuntime = Partial<BacktestResult['runtime']> & {
  // 早期世代的结果里 runtime 用的是 sdkVersion / dataSetVersion——这两个键 Worker 从来没输出过，
  // 库里还有存量，所以读的时候留个兜底；写新代码一律用 qwesdkVersion / datasetManifestHash。
  sdkVersion?: string | null;
  dataSetVersion?: string | null;
};
type ArtifactView = {
  available?: boolean;
  status?: string | null;
  format?: string | null;
  sizeBytes?: number | null;
  expiresAt?: string | null;
  downloadUrl?: string | null;
};
type ResultView = Omit<
  Partial<BacktestResult>,
  'runId' | 'status' | 'summary' | 'series' | 'warnings' | 'runtime' | 'artifacts'
> & {
  runId: string;
  status: BacktestStatus;
  summary?: ResultSummary;
  series?: {
    equityCurve?: ResultCurvePoint[];
    benchmarkCurve?: ResultCurvePoint[];
    drawdownCurve?: Array<{ date: string; drawdown?: number | null }>;
    returnCandles?: ReturnCandle[];
  };
  warnings?: ResultWarning[] | Record<string, string>;
  artifacts?: Record<string, ArtifactView> | null;
  runtime?: ResultRuntime;
  errorCode?: string | null;
  errorMessage?: string | null;
};
type BillingState = components['schemas']['BacktestBilling'] | BillingPending;
type UsageState = components['schemas']['BacktestResourceUsage'];
type TradeRow = components['schemas']['Trade'];
type TradePageState = components['schemas']['PageTrade'] & { error?: string };
type PositionRow = components['schemas']['PositionSnapshot']['items'][number];
type PositionState = Omit<components['schemas']['PositionSnapshot'], 'date'> & { date: string | null };
type ReportState = components['schemas']['BacktestReport'] | ReportGenerating;
type QualityState = components['schemas']['BacktestQualityReport'];
type QualityAlert = components['schemas']['BacktestQualityAlert'];
type DetailTabKey = 'overview' | 'trades' | 'positions';
const TRADE_PAGE_SIZE = 20;
// 筛选条件变化后的合并窗口：连续敲字只发最后一次，避免每个字符一次请求。
const FILTER_DEBOUNCE_MS = 300;
// 个股盈亏聚合按 /trades 的最大页长拉，减少串行翻页次数；页数上限兜住极端高频策略。
const PNL_PAGE_SIZE = 100;
const PNL_MAX_PAGES = 40;
/** 叠加个股时逐笔取成交的页数上限：一只票正常 1~2 页，上限只兜极端高频策略。 */
const OVERLAY_MAX_TRADE_PAGES = 5;
/** 单只标的在本次回测里的盈亏贡献：净现金流累加即盈亏（回测结束强制平仓，持仓必归零）。 */
type PnlRow = {
  symbol: string;
  name: string;
  pnl: number;
  /** 成交额（买+卖），tooltip 展示用。 */
  turnover: number;
  /** 买入金额合计，用来算收益率。 */
  buyAmount: number;
  tradeCount: number;
  firstAt?: string;
  lastAt?: string;
};
/** treemap 数据项：节点名用代码，中文名另存 nameLabel 供 tooltip 使用；value 为盈亏绝对值，决定格子面积。 */
type PnlTreemapDatum = { name: string; nameLabel: string; value: number; pnl: number; turnover: number; tradeCount: number; returnRate: number | null };
/** 叠加在净值图上的个股：价格线 + 该股全部成交（用于标买卖点）。 */
type OverlayState = {
  symbol: string;
  name: string;
  loading: boolean;
  error: string | null;
  /** 按日期升序的收盘价；marketValue / quantity 反推，与成交价同口径。 */
  prices: Array<{ date: string; price: number }>;
  trades: Array<{ date: string; side: 'buy' | 'sell'; price: number; quantity: number }>;
};

function ResultPagination({
  currentPage,
  totalPages,
  totalSummary,
  loading = false,
  onFirst,
  onPrevious,
  onNext,
  onLast
}: {
  currentPage: number;
  totalPages: number | null;
  totalSummary: string;
  loading?: boolean;
  onFirst: () => void;
  onPrevious: () => void;
  onNext: () => void;
  onLast: () => void;
}) {
  if (totalPages === 1) return null;
  return (
    <nav className="result-pagination" aria-label="表格分页">
      <span className="result-pagination-total">{totalSummary}</span>
      <div className="result-pagination-actions">
        <Button aria-label="第一页" title="第一页" size="small" icon={<DoubleLeftOutlined />} disabled={loading || currentPage === 1} onClick={onFirst} />
        <Button aria-label="上一页" title="上一页" size="small" icon={<LeftOutlined />} disabled={loading || currentPage === 1} onClick={onPrevious} />
        <span className="result-pagination-current" aria-current="page">第 {currentPage} 页</span>
        <Button aria-label="下一页" title="下一页" size="small" icon={<RightOutlined />} disabled={loading || (totalPages !== null && currentPage >= totalPages)} onClick={onNext} />
        <Button aria-label="最后一页" title="最后一页" size="small" icon={<DoubleRightOutlined />} disabled={loading || (totalPages !== null && currentPage >= totalPages)} onClick={onLast} />
      </div>
    </nav>
  );
}

/** 盈亏 Top5 榜单：与 treemap 同区，补上小格子读不出的精确金额；点行同样跳到该股成交明细。 */
function PnlRankList({ title, tone, rows, onSelect }: {
  title: string;
  tone: 'up' | 'down';
  rows: PnlRow[];
  onSelect: (symbol: string) => void;
}) {
  return (
    <div className={`result-pnl-rank result-pnl-rank--${tone}`}>
      <h4 className="result-pnl-rank-title">{title}</h4>
      {rows.length === 0 ? (
        <p className="result-pnl-rank-empty">无</p>
      ) : (
        <ol className="result-pnl-rank-list">
          {rows.map((row) => (
            <li key={row.symbol}>
              <button
                type="button"
                className="result-pnl-rank-item"
                title={`持有区间：${pnlHoldingRange(row)}`}
                onClick={() => onSelect(row.symbol)}
              >
                <span className="result-pnl-rank-symbol">{row.symbol}</span>
                <span className="result-pnl-rank-return">{percentOrDash(pnlReturnRate(row))}</span>
                <span className="result-pnl-rank-meta">{numberOrDash(row.turnover, 0)} · {row.tradeCount} 笔</span>
                <span className="result-pnl-rank-hold">{pnlHoldingDaysLabel(row)}</span>
                <span className="result-pnl-rank-value">{numberOrDash(row.pnl, 0)}</span>
              </button>
            </li>
          ))}
        </ol>
      )}
    </div>
  );
}

function currentDevelopmentUserId(): string | undefined {
  try {
    const raw = window.localStorage.getItem('user');
    if (!raw) return undefined;
    const user = JSON.parse(raw) as { id?: string; userId?: string };
    return user.id || user.userId;
  } catch {
    return undefined;
  }
}

function numberOrDash(value: number | null | undefined, digits = 2): string {
  return value === null || value === undefined || Number.isNaN(Number(value)) ? '--' : Number(value).toLocaleString('zh-CN', { minimumFractionDigits: digits, maximumFractionDigits: digits });
}

function percentOrDash(value: number | null | undefined): string {
  return value === null || value === undefined || Number.isNaN(Number(value)) ? '--' : `${(Number(value) * 100).toFixed(2)}%`;
}

function quantityOrDash(value: number | null | undefined): string {
  return value === null || value === undefined || Number.isNaN(Number(value)) ? '--' : Number(value).toLocaleString('zh-CN', { maximumFractionDigits: 2 });
}

function shortHash(value: string | null | undefined): string {
  if (!value) return '--';
  if (value.length <= 22) return value;
  return `${value.slice(0, 16)}…${value.slice(-6)}`;
}

function signedTone(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(Number(value)) || Number(value) === 0) return '';
  return Number(value) > 0 ? 'up' : 'down';
}

/**
 * 回撤类指标专用色调：中性色，不参与红涨绿跌。
 *
 * 最大回撤、历史 VaR、历史 CVaR 都是「损失幅度」而不是「方向」：
 * - 走方向色（down）：红涨绿跌下它们恒为负，会显示成绿色，读起来像在涨；
 * - 走 danger 色：深色主题下 --hx-danger 与 --hx-rise 同为 #ff7875，
 *   关键指标区里会与收益红混成一片，读者分不出哪个是收益、哪个是风险。
 *
 * 中性色下负号本身已说明方向，颜色只表达「这是一个风险幅度数字」。
 * 与「我的策略」卡片、回测列表保持同一口径。
 */
function drawdownTone(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '';
  return 'neutral';
}

/** 色块上的文字色：取对比度更高的一侧。0.179 是「白字 / 纯黑字」对比度相等的分界点；
 *  用纯黑而非深灰，才能把最差对比度顶到 4.5:1（WCAG AA）以上——色块中间调最容易糊。 */
function readableInk(rgb: number[]): string {
  const [r, g, b] = rgb.map((channel) => {
    const value = channel / 255;
    return value <= 0.03928 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.179 ? '#000000' : '#ffffff';
}

/**
 * 个股盈亏色块：红=盈利、绿=亏损（与 --rs-up / --rs-down 同源）。
 * 深浅按 |盈亏| 的**分位数** rank(0..1) 映射而非线性极值——否则一只极端票会把
 * 其余格子全压成一片浅色。最弱也留 0.45 强度，保证每格都能看出红/绿方向。
 */
function pnlCellStyle(pnl: number, rank: number, dark: boolean): { color: string; ink: string } {
  const base = pnl >= 0
    ? (dark ? [255, 120, 117] : [199, 54, 47])
    : (dark ? [115, 209, 61] : [31, 122, 77]);
  const background = dark ? [17, 26, 30] : [255, 255, 255];
  const strength = 0.45 + 0.55 * Math.min(1, Math.max(0, rank));
  const rgb = base.map((channel, index) => Math.round(background[index] + (channel - background[index]) * strength));
  return { color: `rgb(${rgb.join(',')})`, ink: readableInk(rgb) };
}

/** 按 |盈亏| 升序给出每只票的分位（0 最弱、1 最强），供色阶取深浅。 */
function pnlRanks(rows: PnlRow[]): Map<string, number> {
  const ordered = [...rows].sort((a, b) => Math.abs(a.pnl) - Math.abs(b.pnl));
  return new Map(ordered.map((row, index) => [row.symbol, ordered.length > 1 ? index / (ordered.length - 1) : 1]));
}

/** 收益率 = 盈亏 ÷ 买入金额；没有买入金额（数据缺失）时返回 null 而不是 0。 */
function pnlReturnRate(row: PnlRow): number | null {
  return row.buyAmount > 0 ? row.pnl / row.buyAmount : null;
}

/** 持有天数：首次买入到末次卖出的自然日跨度；缺时间戳时返回 null。 */
function pnlHoldingDays(row: PnlRow): number | null {
  const { firstAt, lastAt } = row;
  if (!firstAt || !lastAt) return null;
  const first = Date.parse(firstAt);
  const last = Date.parse(lastAt);
  if (Number.isNaN(first) || Number.isNaN(last)) return null;
  return Math.max(0, Math.round((last - first) / 86_400_000));
}

/** 榜单列里的持有天数；拿不到就占位，不假装是 0 天。 */
function pnlHoldingDaysLabel(row: PnlRow): string {
  const days = pnlHoldingDays(row);
  return days === null ? '--' : `${days} 天`;
}

/** 持有区间：首末成交日期 + 自然日跨度，用于行 tooltip（比列里多给具体日期）。 */
function pnlHoldingRange(row: PnlRow): string {
  const { firstAt, lastAt } = row;
  const days = pnlHoldingDays(row);
  if (days === null || !firstAt || !lastAt) return '--';
  return `${firstAt.slice(0, 10)} → ${lastAt.slice(0, 10)}（${days} 天）`;
}

/** 成交时间（UTC ISO 串）取自然日，与净值曲线的日期键对齐。 */
function tradeDateKey(executedAt: string): string {
  return String(executedAt || '').slice(0, 10);
}

/**
 * 把持仓快照反推成收盘价序列。
 *
 * <p>结果里没有逐日行情，但持仓快照的 marketValue / quantity 就是当日收盘价——这个结论
 * 用 002027 的成交价核过：成交价 123.6516 ≈ 当日 open 123.6416 + 0.01 滑点，而
 * marketValue/quantity = 123.148 = 当日 close。数量为 0 或市值缺失的日期直接跳过，
 * 否则会算出 0 或 Infinity 并在图上画出一条垂直掉到 0 的线。</p>
 */
function pricesFromPositions(items: Array<{ date: string; quantity: number | null; marketValue: number | null }>) {
  return items
    .map((item) => {
      const quantity = Number(item.quantity);
      const marketValue = Number(item.marketValue);
      if (!Number.isFinite(quantity) || !Number.isFinite(marketValue) || quantity <= 0) return null;
      const price = marketValue / quantity;
      return Number.isFinite(price) && price > 0 ? { date: item.date, price } : null;
    })
    .filter((point): point is { date: string; price: number } => point !== null)
    .sort((left, right) => (left.date < right.date ? -1 : left.date > right.date ? 1 : 0));
}

/**
 * 把价格序列归一到首个价格 = 1，好和账户净值（同样从 1 起）画在同一根轴上。
 * 这样两条线的斜率可以直接比，读者不需要在脑子里换算价格量纲。
 */
function normalizePrices(points: Array<{ date: string; price: number }>) {
  const base = points.find((point) => point.price > 0)?.price;
  if (!base) return points.map((point) => ({ date: point.date, value: null as number | null }));
  return points.map((point) => ({ date: point.date, value: point.price / base }));
}

function MetricLabel({ label, note, placement = 'top' }: { label: string; note: string; placement?: 'top' | 'topLeft' }) {
  return (
    <Tooltip
      title={<span className="result-tip">{note}</span>}
      placement={placement}
      trigger={['hover', 'focus']}
      styles={{ root: { maxWidth: 'min(340px, calc(100vw - 32px))' } }}
      getPopupContainer={() => document.body}
    >
      <span className="result-tip-label" tabIndex={0}>{label}</span>
    </Tooltip>
  );
}

function ResultFigure({ label, value, note, tone }: { label: string; value: string; note: string; tone?: string }) {
  return (
    <div className={tone ? `result-figure ${tone}` : 'result-figure'}>
      <span className="result-figure-value">{value}</span>
      <span className="result-figure-label"><MetricLabel label={label} note={note} /></span>
    </div>
  );
}

function bytesLabel(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '--';
  const bytes = Number(value);
  if (bytes < 1024) return `${bytes.toLocaleString('zh-CN')} 字节`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export function formatTradeDate(value: string | null | undefined): string {
  if (!value) return '--';
  const match = /^(\d{4}-\d{2}-\d{2})/.exec(value);
  return match ? match[1] : value;
}

function returnChartDateAtPixel(chart: EChartsType, dates: string[], pixelX: number): string {
  if (dates.length === 0 || !Number.isFinite(pixelX)) return '';
  if (dates.length === 1) return dates[0];
  const firstPixel = chart.convertToPixel({ xAxisIndex: 0 }, dates[0]);
  const lastPixel = chart.convertToPixel({ xAxisIndex: 0 }, dates[dates.length - 1]);
  if (typeof firstPixel !== 'number' || typeof lastPixel !== 'number') return '';
  if (!Number.isFinite(firstPixel) || !Number.isFinite(lastPixel)) return '';
  const left = Math.min(firstPixel, lastPixel);
  const right = Math.max(firstPixel, lastPixel);
  // 日期轴文字在绘图区外，留半根 K 线的命中范围，点击文字也能选中对应日期。
  const step = Math.abs(lastPixel - firstPixel) / (dates.length - 1);
  const hitSlop = Math.max(step / 2, 1);
  if (pixelX < left - hitSlop || pixelX > right + hitSlop) return '';
  const dataIndex = Math.round(Number(chart.convertFromPixel({ xAxisIndex: 0 }, pixelX)));
  return Number.isFinite(dataIndex) && dataIndex >= 0 && dataIndex < dates.length ? dates[dataIndex] : '';
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === 'object' && !Array.isArray(value);
}

function textValue(value: unknown): string {
  return typeof value === 'string' && value.trim() ? value.trim() : '';
}

export function riskLines(snapshot: Record<string, unknown> | null | undefined): string[] {
  if (!snapshot) return ['未能读取本次冻结的风控规则。'];
  const risk = isRecord(snapshot.riskRuleSet) ? snapshot.riskRuleSet : null;
  const version = textValue(risk?.versionId) || textValue(snapshot.riskRuleSetVersionId);
  const body = risk && isRecord(risk.snapshot) ? risk.snapshot : null;
  const bodyEntries = body
    ? Object.entries(body).filter(([, value]) => value !== null && value !== undefined && value !== '')
    : [];
  const events = risk && Array.isArray(risk.events) ? risk.events : [];
  const lines: string[] = [];
  if (!version && bodyEntries.length === 0) {
    lines.push('本次回测没有冻结风控规则。');
  } else if (version && bodyEntries.length === 0) {
    lines.push(`规则版本：${version}`);
    lines.push('本次只保存了规则版本，没有规则正文。');
  } else {
    if (version) lines.push(`规则版本：${version}`);
    bodyEntries.forEach(([key, value]) => {
      lines.push(`${key}：${typeof value === 'object' ? JSON.stringify(value) : String(value)}`);
    });
  }
  if (events.length === 0) {
    lines.push('本次没有记录到风控拦截。');
  } else {
    events.forEach((event) => {
      if (typeof event === 'string' && event.trim()) lines.push(event.trim());
      else if (isRecord(event) && textValue(event.message)) lines.push(textValue(event.message));
    });
  }
  return lines;
}

function downloadTextFile(filename: string, content: string, type: string) {
  const blob = new Blob([content], { type });
  const objectUrl = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = objectUrl;
  anchor.download = filename;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  URL.revokeObjectURL(objectUrl);
}

function resultErrorMessage(error: unknown): string {
  if (error && typeof error === 'object') {
    const responseData = 'response' in error
      && error.response
      && typeof error.response === 'object'
      && 'data' in error.response
      && error.response.data
      && typeof error.response.data === 'object'
      ? error.response.data as { message?: unknown; errorCode?: unknown }
      : undefined;
    if (typeof responseData?.message === 'string') return responseData.message;
    if (typeof responseData?.errorCode === 'string') return responseData.errorCode;
    if ('message' in error && typeof error.message === 'string') return error.message;
  }
  return '结果加载失败';
}

export default function BacktestResultSummary() {
  const { runId } = useParams<{ runId: string }>();
  const navigate = useNavigate();
  const [result, setResult] = useState<ResultView | null>(null);
  const [strategyName, setStrategyName] = useState('');
  const [requestSnapshot, setRequestSnapshot] = useState<Record<string, unknown> | null | undefined>(undefined);
  const [billing, setBilling] = useState<BillingState | null>(null);
  const [usage, setUsage] = useState<UsageState | null>(null);
  const [detailTab, setDetailTab] = useState<DetailTabKey>('trades');
  const [pnlRows, setPnlRows] = useState<PnlRow[] | null>(null);
  const [pnlLoading, setPnlLoading] = useState(false);
  const [pnlTruncated, setPnlTruncated] = useState(false);
  // 叠加在净值图上的个股；null 表示没开叠加。请求带序号，避免连点两只票时旧响应盖掉新的。
  const [overlay, setOverlay] = useState<OverlayState | null>(null);
  const overlayRequest = useRef(0);
  const pnlCache = useRef<Map<string, PnlRow[]>>(new Map());
  const pnlLoadingRef = useRef<string | null>(null);
  const { theme } = useThemePreference();
  const darkTheme = theme === 'dark';
  // 图表用色：暗色面板的底色是 #111A1E，原来的深墨蓝净值线在它上面只有约 1.2:1 对比度，
  // 等于看不见。亮色沿用原来的墨蓝，暗色换成浅墨。
  const chartInk = useMemo(() => (darkTheme
    ? { nav: '#E6EDF3', benchmark: '#9AA7B4', emphasis: '#E6EDF3' }
    : { nav: '#1A2332', benchmark: '#5C6B7A', emphasis: '#1A2332' }), [darkTheme]);
  const [tradePage, setTradePage] = useState<TradePageState | null>(null);
  const [tradePageNumber, setTradePageNumber] = useState(1);
  const [tradeLoading, setTradeLoading] = useState(false);
  const tradeCursors = useRef<Array<string | null>>([null]);
  // 查询序号：筛选条件连续变化、或翻页点得很快时，先发出的慢响应不能盖掉后发的结果。
  const tradeRequest = useRef(0);
  const positionRequest = useRef(0);
  const [tradeSymbol, setTradeSymbol] = useState('');
  const [tradeSide, setTradeSide] = useState<TradeQuery['side']>();
  const [tradeDate, setTradeDate] = useState('');
  const detailSectionRef = useRef<HTMLDivElement>(null);
  const [positionSnapshot, setPositionSnapshot] = useState<PositionState | null>(null);
  const [positionDate, setPositionDate] = useState('');
  const [positionPageNumber, setPositionPageNumber] = useState(1);
  const [positionLoading, setPositionLoading] = useState(false);
  const [report, setReport] = useState<ReportState | null>(null);
  const [reportLoading, setReportLoading] = useState(false);
  const [reportError, setReportError] = useState('');
  const [quality, setQuality] = useState<QualityState | null>(null);
  const [qualityLoading, setQualityLoading] = useState(false);
  const [qualityError, setQualityError] = useState('');
  const [qualityExpanded, setQualityExpanded] = useState(false);
  const [artifactLoading, setArtifactLoading] = useState('');
  const [artifactError, setArtifactError] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const activeRunIdRef = useRef(runId);
  const resultRequestSequence = useRef(0);
  const runRequestSequence = useRef(0);
  const resultChartGroup = `backtest-result-${runId || 'unknown'}`;
  activeRunIdRef.current = runId;

  const connectResultCharts = useCallback((chart: EChartsType) => {
    chart.group = resultChartGroup;
    echarts.connect(resultChartGroup);
  }, [resultChartGroup]);
  // 收益 K 线图实例：方向键移动十字星、选中日高亮都要靠它派发 action。
  const returnChartRef = useRef<EChartsType | null>(null);
  const returnChartDatesRef = useRef<string[]>([]);
  const selectReturnDateRef = useRef<(date: string) => void>(() => undefined);
  const handleReturnChartReady = useCallback((chart: EChartsType) => {
    if (returnChartRef.current !== chart) {
      // onEvents 只会在命中图形元素时触发；默认全区间有上千根 K 线，点击绘图区空白处
      // 往往落不到不足 1px 的柱体上。监听 ZRender 画布点击并按 x 坐标换算最近交易日。
      chart.getZr().on('click', (event) => {
        const date = returnChartDateAtPixel(chart, returnChartDatesRef.current, event.offsetX);
        if (date) selectReturnDateRef.current(date);
      });
    }
    returnChartRef.current = chart;
    connectResultCharts(chart);
  }, [connectResultCharts]);

  useEffect(() => () => echarts.disconnect(resultChartGroup), [resultChartGroup]);

  const loadResult = useCallback(async () => {
    const requestId = resultRequestSequence.current + 1;
    resultRequestSequence.current = requestId;
    const requestRunId = runId;
    setLoading(true);
    setError('');
    if (!runId) {
      setResult(null);
      setError('缺少回测 ID');
      setLoading(false);
      return;
    }
    try {
      const nextResult = await typedBacktestClient.getResult(runId, currentDevelopmentUserId()) as ResultView;
      if (requestId === resultRequestSequence.current && activeRunIdRef.current === requestRunId) setResult(nextResult);
    } catch (loadError) {
      if (requestId === resultRequestSequence.current && activeRunIdRef.current === requestRunId) {
        setResult(null);
        setError(resultErrorMessage(loadError));
      }
    } finally {
      if (requestId === resultRequestSequence.current && activeRunIdRef.current === requestRunId) setLoading(false);
    }
  }, [runId]);

  useEffect(() => { loadResult(); }, [loadResult]);

  const loadRunMetadata = useCallback(async () => {
    const requestId = runRequestSequence.current + 1;
    runRequestSequence.current = requestId;
    const requestRunId = runId;
    setStrategyName('');
    setRequestSnapshot(undefined);
    if (!runId) return;
    try {
      const run = await typedBacktestClient.getRun(runId, currentDevelopmentUserId());
      const snapshot = run.requestSnapshot;
      const name = snapshot?.strategyName;
      if (requestId === runRequestSequence.current && activeRunIdRef.current === requestRunId) {
        setStrategyName(typeof name === 'string' ? name.trim() : '');
        setRequestSnapshot(snapshot && typeof snapshot === 'object' ? snapshot : {});
      }
    } catch {
      if (requestId === runRequestSequence.current && activeRunIdRef.current === requestRunId) {
        setStrategyName('');
        setRequestSnapshot(null);
      }
    }
  }, [runId]);

  useEffect(() => { loadRunMetadata(); }, [loadRunMetadata]);

  const loadBilling = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    try {
      const nextBilling = await typedBacktestClient.getBilling(runId, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) setBilling(nextBilling);
    } catch {
      if (activeRunIdRef.current === requestRunId) setBilling(null);
    }
  }, [runId]);

  useEffect(() => { loadBilling(); }, [loadBilling]);

  const loadUsage = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    try {
      const nextUsage = await typedBacktestClient.getUsage(runId, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) setUsage(nextUsage);
    } catch {
      if (activeRunIdRef.current === requestRunId) setUsage(null);
    }
  }, [runId]);

  useEffect(() => { loadUsage(); }, [loadUsage]);

  const loadQuality = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    setQualityLoading(true);
    setQualityError('');
    try {
      const response = await typedBacktestClient.getQuality(runId, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) {
        if ('status' in response && response.status === 'persisting') {
          setQuality(null);
        } else if ('qualityStatus' in response) {
          setQuality(response as QualityState);
        } else {
          setQuality(null);
        }
      }
    } catch (loadError) {
      if (activeRunIdRef.current === requestRunId) {
        setQuality(null);
        setQualityError(resultErrorMessage(loadError));
      }
    } finally {
      if (activeRunIdRef.current === requestRunId) setQualityLoading(false);
    }
  }, [runId]);

  useEffect(() => {
    if (result?.status === 'succeeded') loadQuality();
  }, [loadQuality, result?.status]);

  const generateReport = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    setReportLoading(true);
    setReportError('');
    try {
      const nextReport = await typedBacktestClient.generateReport(runId, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) setReport(nextReport);
    } catch (reportLoadError) {
      if (activeRunIdRef.current === requestRunId) setReportError(resultErrorMessage(reportLoadError));
    } finally {
      if (activeRunIdRef.current === requestRunId) setReportLoading(false);
    }
  }, [runId]);

  const loadTrades = useCallback(async (page = 1, symbolOverride?: string) => {
    if (!runId) return;
    const requestRunId = runId;
    const requestId = ++tradeRequest.current;
    // symbolOverride 让「点 treemap 格子跳明细」能在 setTradeSymbol 生效前就用新标的查询。
    const symbol = symbolOverride ?? tradeSymbol;
    const cursor = page > 1 ? tradeCursors.current[page - 1] : null;
    if (page > 1 && !cursor) return;
    // 只有最后一次发出的请求才有权写状态：否则连打三个字符时，第一个字符的慢响应
    // 会最后落地，把筛选结果和页码一起改回去。
    const isCurrent = () => requestId === tradeRequest.current && activeRunIdRef.current === requestRunId;
    setTradeLoading(true);
    try {
      const nextTradePage = await typedBacktestClient.getTrades(runId, {
        cursor: cursor || undefined,
        pageSize: TRADE_PAGE_SIZE,
        symbol: symbol || undefined,
        side: tradeSide || undefined,
        date: tradeDate || undefined
      }, currentDevelopmentUserId());
      if (!isCurrent()) return;
      if (page === 1) tradeCursors.current = [null];
      if (nextTradePage.nextCursor) tradeCursors.current[page] = nextTradePage.nextCursor;
      setTradePageNumber(page);
      setTradePage(nextTradePage);
    } catch (loadError) {
      if (isCurrent()) {
        setTradePageNumber(page);
        setTradePage({ items: [], nextCursor: null, hasNext: false, error: resultErrorMessage(loadError) });
      }
    } finally {
      if (isCurrent()) setTradeLoading(false);
    }
  }, [runId, tradeDate, tradeSide, tradeSymbol]);

  const loadLastTradePage = useCallback(async () => {
    if (!runId || !tradePage?.hasNext || tradeLoading) return;
    const requestRunId = runId;
    const requestId = ++tradeRequest.current;
    const isCurrent = () => requestId === tradeRequest.current && activeRunIdRef.current === requestRunId;
    const visited = new Set<string>();
    let page = tradePageNumber;
    let cursor = tradePage.nextCursor;
    let lastPage = tradePage;
    setTradeLoading(true);
    try {
      while (cursor) {
        if (visited.has(cursor)) throw new Error('交易分页游标重复，无法定位末页');
        visited.add(cursor);
        const nextPageNumber = page + 1;
        tradeCursors.current[page] = cursor;
        lastPage = await typedBacktestClient.getTrades(runId, {
          cursor,
          pageSize: TRADE_PAGE_SIZE,
          symbol: tradeSymbol || undefined,
          side: tradeSide || undefined,
          date: tradeDate || undefined
        }, currentDevelopmentUserId());
        if (!isCurrent()) return;
        page = nextPageNumber;
        cursor = lastPage.nextCursor;
      }
      setTradePageNumber(page);
      setTradePage(lastPage);
    } catch (loadError) {
      if (isCurrent()) {
        setTradePage({ ...lastPage, error: resultErrorMessage(loadError) });
      }
    } finally {
      if (isCurrent()) setTradeLoading(false);
    }
  }, [runId, tradeDate, tradePage, tradePageNumber, tradeSide, tradeSymbol, tradeLoading]);

  const loadPositions = useCallback(async (date = positionDate) => {
    if (!runId) return;
    const requestRunId = runId;
    const requestId = ++positionRequest.current;
    const isCurrent = () => requestId === positionRequest.current && activeRunIdRef.current === requestRunId;
    const requestedDate = date || undefined;
    setPositionLoading(true);
    try {
      const nextPositionSnapshot = await typedBacktestClient.getPositions(runId, requestedDate, currentDevelopmentUserId());
      if (isCurrent()) {
        setPositionSnapshot(nextPositionSnapshot);
        setPositionPageNumber(1);
        if (!requestedDate && nextPositionSnapshot?.date) setPositionDate(nextPositionSnapshot.date);
      }
    } catch (loadError) {
      if (isCurrent()) setPositionSnapshot({ date: requestedDate || null, items: [], capabilityMessage: resultErrorMessage(loadError) });
    } finally {
      if (isCurrent()) setPositionLoading(false);
    }
  }, [positionDate, runId]);
  // 图表事件处理器要稳定：echarts-for-react 一旦发现 onEvents 变了就会 dispose 重建图表，
  // 重建会把 dataZoom 缩放重置。用 ref 取最新的 loadPositions，处理器就不随它变。
  const loadPositionsRef = useRef(loadPositions);
  loadPositionsRef.current = loadPositions;

  const selectReturnDate = useCallback((date: string) => {
    if (!date) return;
    setTradeDate(date);
    setPositionDate(date);
    void loadPositionsRef.current(date);
  }, []);
  selectReturnDateRef.current = selectReturnDate;

  // 点 treemap 格子 → 切到交易明细并按标的筛选；同样用 ref 固定处理器身份。
  const loadTradesRef = useRef(loadTrades);
  loadTradesRef.current = loadTrades;

  /**
   * 汇总每只标的的盈亏贡献。
   *
   * 口径：回测结束时引擎会强制平仓（close_positions_on_finish=True），每只票持仓必归零，
   * 所以「该票所有成交的 netCashFlow 累加」就等于它的最终盈亏（已含佣金/印花税/过户费），
   * 不需要成本基础。`/trades` 是游标分页且每页上限 100，只能串行翻页拉全量；结果按 runId 缓存。
   */
  const loadPnlBySymbol = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    const cached = pnlCache.current.get(requestRunId);
    if (cached) {
      setPnlRows(cached);
      return;
    }
    if (pnlLoadingRef.current === requestRunId) return;
    pnlLoadingRef.current = requestRunId;
    setPnlLoading(true);
    try {
      const bySymbol = new Map<string, PnlRow>();
      let cursor: string | undefined;
      let truncated = false;
      for (let page = 0; page < PNL_MAX_PAGES; page += 1) {
        const chunk = await typedBacktestClient.getTrades(requestRunId, { cursor, pageSize: PNL_PAGE_SIZE }, currentDevelopmentUserId());
        if (activeRunIdRef.current !== requestRunId) return;
        for (const trade of chunk?.items || []) {
          if (!trade?.symbol) continue;
          const row = bySymbol.get(trade.symbol) || {
            symbol: trade.symbol, name: '', pnl: 0, turnover: 0, buyAmount: 0, tradeCount: 0
          };
          const gross = Math.abs(Number(trade.grossAmount || 0));
          row.pnl += Number(trade.netCashFlow || 0);
          row.turnover += gross;
          if (trade.side === 'buy') row.buyAmount += gross;
          row.tradeCount += 1;
          if (!row.name && trade.name) row.name = trade.name;
          // 成交时间都是同一格式的 UTC ISO 串，字典序即时间序。
          if (trade.executedAt) {
            if (!row.firstAt || trade.executedAt < row.firstAt) row.firstAt = trade.executedAt;
            if (!row.lastAt || trade.executedAt > row.lastAt) row.lastAt = trade.executedAt;
          }
          bySymbol.set(trade.symbol, row);
        }
        const nextCursor = chunk?.nextCursor || undefined;
        if (!chunk?.hasNext || !nextCursor) break;
        cursor = nextCursor;
        if (page === PNL_MAX_PAGES - 1) truncated = true;
      }
      const rows = [...bySymbol.values()].sort((a, b) => b.pnl - a.pnl);
      pnlCache.current.set(requestRunId, rows);
      if (activeRunIdRef.current === requestRunId) {
        setPnlRows(rows);
        setPnlTruncated(truncated);
      }
    } catch {
      // 个股盈亏只是补充视图：失败时静默隐藏该区块，不打断主结果。
      if (activeRunIdRef.current === requestRunId) setPnlRows([]);
    } finally {
      pnlLoadingRef.current = null;
      if (activeRunIdRef.current === requestRunId) setPnlLoading(false);
    }
  }, [runId]);

  // 切换回测时先清掉上一份聚合，避免短暂显示别的任务的图。
  useEffect(() => {
    setPnlRows(null);
    setPnlTruncated(false);
    // 叠加的个股属于上一个 run，换任务时必须一起清掉，否则会把旧价格线画到新净值上。
    overlayRequest.current += 1;
    setOverlay(null);
  }, [runId]);

  // 必须排在下面「交易明细」那个 effect 之前：同一轮提交里先发出聚合请求，
  // 后续 tab 的请求才是最后一次调用，不会打乱既有的 getTrades 调用断言。
  useEffect(() => {
    if (result?.status === 'succeeded') void loadPnlBySymbol();
  }, [loadPnlBySymbol, result?.status]);

  /**
   * 在净值图上叠加一只票：价格线走持仓快照，买卖点走成交记录。
   *
   * <p>成交记录复用已有的全量聚合（pnlCache 里就是这只票的全部成交），但那个聚合只留了
   * 首末时间和笔数，没有逐笔。所以这里按 symbol 单独翻页取成交——一只票通常只有几笔到
   * 几十笔，一两页就够；页数仍设上限，避免极端高频策略把页面拖死。</p>
   */
  const loadOverlay = useCallback(async (symbol: string, name = '') => {
    if (!runId || !symbol) return;
    const requestId = overlayRequest.current + 1;
    overlayRequest.current = requestId;
    const requestRunId = runId;
    setOverlay({ symbol, name, loading: true, error: null, prices: [], trades: [] });
    try {
      const [series, trades] = await Promise.all([
        typedBacktestClient.getSymbolPositionSeries(requestRunId, symbol, currentDevelopmentUserId()),
        (async () => {
          const collected: OverlayState['trades'] = [];
          let cursor: string | undefined;
          for (let page = 0; page < OVERLAY_MAX_TRADE_PAGES; page += 1) {
            const chunk = await typedBacktestClient.getTrades(requestRunId, { cursor, pageSize: PNL_PAGE_SIZE, symbol }, currentDevelopmentUserId());
            for (const trade of chunk?.items || []) {
              if (!trade?.executedAt || (trade.side !== 'buy' && trade.side !== 'sell')) continue;
              collected.push({
                date: tradeDateKey(trade.executedAt),
                side: trade.side,
                price: Number(trade.price || 0),
                quantity: Number(trade.quantity || 0)
              });
            }
            if (!chunk?.hasNext || !chunk.nextCursor) break;
            cursor = chunk.nextCursor;
          }
          return collected;
        })()
      ]);
      if (overlayRequest.current !== requestId || activeRunIdRef.current !== requestRunId) return;
      setOverlay({
        symbol,
        name,
        loading: false,
        error: null,
        prices: pricesFromPositions(series?.items || []),
        trades
      });
    } catch (loadError) {
      if (overlayRequest.current !== requestId || activeRunIdRef.current !== requestRunId) return;
      setOverlay({ symbol, name, loading: false, error: resultErrorMessage(loadError), prices: [], trades: [] });
    }
  }, [runId]);

  const clearOverlay = useCallback(() => {
    overlayRequest.current += 1;
    setOverlay(null);
  }, []);

  const handlePnlSelect = useCallback((symbol: string) => {
    if (!symbol) return;
    setTradeSymbol(symbol);
    setDetailTab('trades');
    void loadTradesRef.current(1, symbol);
    // 同一个动作同时开叠加：点格子的意图是「看这只票」，价格线和明细是同一件事的两面。
    const row = (pnlRows || []).find((item) => item.symbol === symbol);
    void loadOverlay(symbol, row?.name || '');
    const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    detailSectionRef.current?.scrollIntoView?.({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'start' });
  }, [loadOverlay, pnlRows]);

  const pnlChartEvents = useMemo(() => ({
    click: (params: { name?: unknown }) => handlePnlSelect(String(params?.name || ''))
  }), [handlePnlSelect]);

  // 切页签、改筛选条件都从这里发起查询。依赖只放筛选值，不放 loadTrades/loadPositions——
  // 这两个函数的身份跟着筛选值变，放进依赖等于「每敲一个字符发一次请求」。
  // 中间那 300ms 的合并窗口再挡一次，连打三个字符只会发一次。
  useEffect(() => {
    if (result?.status !== 'succeeded') return undefined;
    if (detailTab !== 'trades' && detailTab !== 'positions') return undefined;
    const timer = window.setTimeout(() => {
      if (detailTab === 'trades') void loadTradesRef.current(1);
      else void loadPositionsRef.current();
    }, FILTER_DEBOUNCE_MS);
    return () => window.clearTimeout(timer);
  }, [detailTab, result?.status, tradeDate, tradeSide, tradeSymbol]);

  useEffect(() => {
    if (!tradeDate) return;
    const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    detailSectionRef.current?.scrollIntoView?.({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'start' });
  }, [tradeDate]);

  const summary = result?.summary || {};
  const equityCurve = useMemo<ResultCurvePoint[]>(() => result?.series?.equityCurve || [], [result]);
  const benchmarkCurve = useMemo<ResultCurvePoint[]>(() => result?.series?.benchmarkCurve || [], [result]);
  const returnCandles = useMemo<ReturnCandle[]>(() => result?.series?.returnCandles || [], [result]);
  const chartDates = useMemo(() => [...new Set([
    ...returnCandles.map((candle) => candle.date),
    ...equityCurve.map((point) => point.date),
    ...benchmarkCurve.map((point) => point.date)
  ].filter(Boolean))].sort(), [benchmarkCurve, equityCurve, returnCandles]);
  returnChartDatesRef.current = chartDates;
  const returnCandleOption = useMemo(() => {
    const candleByDate = new Map(returnCandles.map((candle) => [candle.date, candle] as const));
    return {
      tooltip: {
        trigger: 'axis',
        axisPointer: { type: 'cross' },
        formatter: formatReturnCandleTooltip
      },
      dataZoom: [
        { id: 'result-inside-zoom', type: 'inside', xAxisIndex: 0, filterMode: 'none' },
        // Connected charts resolve zoom actions by dataZoom ID, so mirror the NAV slider without rendering a second one.
        { id: 'result-time-axis', type: 'slider', show: false, xAxisIndex: 0, filterMode: 'none' }
      ],
      grid: { left: 8, right: 16, top: 24, bottom: 8, containLabel: true },
      xAxis: { type: 'category', triggerEvent: true, data: chartDates },
      yAxis: { type: 'value', scale: true, axisLabel: { formatter: formatReturnPercent } },
      series: [{
        name: '累计收益率',
        type: 'candlestick',
        cursor: 'pointer',
        // 选中日的深色描边走 emphasis，由 dispatchAction 触发——不再把 tradeDate 编进 option，
        // 否则每次点选都会重建 option、setOption 把 dataZoom 的缩放重置回全区间。
        emphasis: { itemStyle: { borderColor: chartInk.emphasis, borderColor0: chartInk.emphasis, borderWidth: 2 } },
        data: chartDates.map((date) => {
          const candle = candleByDate.get(date);
          if (!candle) return '-';
          return [candle.open, candle.close, candle.low, candle.high];
        }),
        itemStyle: { color: '#cf1322', color0: '#389e0d', borderColor: '#cf1322', borderColor0: '#389e0d' }
      }]
    };
  }, [chartDates, chartInk, returnCandles]);
  const chartOption = useMemo(() => {
    const equityByDate = new Map(equityCurve.map((point) => [point.date, point.normalizedValue] as const));
    const benchmarkByDate = new Map(benchmarkCurve.map((point) => [point.date, point.normalizedValue] as const));
    // 叠加层：价格归一到区间首日 = 1，和账户净值同尺度。
    const overlayPrices = overlay ? normalizePrices(overlay.prices) : [];
    const overlayPriceByDate = new Map(overlayPrices.map((point) => [point.date, point.value] as const));
    // 买卖点标在个股自己的价格线上：看图的人关心的是「这只票在这个价位进、那个价位出」，
    // 标在净值上还得在脑子里换算。纵坐标取归一后的价格，所以和价格线同一条曲线。
    // 卖出的那天通常已经清仓，持仓快照里没有这只票（191 笔卖出里 185 笔如此），
    // 价格线在那里本来就是断的——用成交价/首日价补一个点，标记才不会整条消失。
    const basePrice = overlay?.prices.find((point) => point.price > 0)?.price;
    const markerSeries = overlay && overlay.trades.length > 0
      ? [{
        name: `${overlay.symbol} 买卖点`,
        type: 'scatter',
        symbolSize: 10,
        z: 7,
        data: overlay.trades.map((trade) => {
          const fromSnapshot = overlayPriceByDate.get(trade.date);
          const normalized = fromSnapshot ?? (basePrice && trade.price > 0 ? trade.price / basePrice : null);
          return {
            value: [trade.date, normalized ?? null],
            symbol: 'triangle',
            // 买点朝上、卖点朝下：同一个三角形转 180° 就是「进」和「出」。
            symbolRotate: trade.side === 'buy' ? 0 : 180,
            itemStyle: { color: trade.side === 'buy' ? '#C7362F' : '#1F7A4D' },
            label: {
              show: true,
              position: trade.side === 'buy' ? 'bottom' : 'top',
              fontSize: 10,
              color: trade.side === 'buy' ? '#C7362F' : '#1F7A4D',
              formatter: trade.side === 'buy' ? '买' : '卖'
            },
            trade
          };
        }).filter((datum) => datum.value[1] !== null)
      }]
      : [];
    return {
      tooltip: {
        trigger: 'axis',
        // 净值和价格同轴（价格已归一），但买卖点要额外给出真实成交价，所以自己拼 tooltip。
        valueFormatter: (value: number | string) => value === null || value === undefined || value === '' ? '--' : Number(value).toFixed(2),
        formatter: (params: unknown) => {
          const points = Array.isArray(params) ? params as Array<{ seriesName?: string; axisValue?: string; data?: { trade?: OverlayState['trades'][number] }; value?: unknown }> : [];
          if (points.length === 0) return '';
          const lines = [points[0].axisValue || ''];
          points.forEach((point) => {
            const trade = point.data?.trade;
            if (trade) {
              // 标记落在价格线上（归一值），真实成交价和股数只有这里能看到。
              lines.push(`${point.seriesName}：${trade.side === 'buy' ? '买入' : '卖出'} ${numberOrDash(trade.price, 2)} × ${numberOrDash(trade.quantity, 0)}`);
              return;
            }
            const raw = Array.isArray(point.value) ? point.value[1] : point.value;
            if (raw === null || raw === undefined || raw === '') return;
            lines.push(`${point.seriesName}：${Number(raw).toFixed(2)}`);
          });
          return lines.join('<br/>');
        }
      },
      legend: { data: ['账户净值', '沪深300', ...(overlay ? [`${overlay.symbol}（归一）`] : [])] },
      dataZoom: [
        { id: 'result-inside-zoom', type: 'inside', xAxisIndex: 0, filterMode: 'none' },
        { id: 'result-time-axis', type: 'slider', xAxisIndex: 0, height: 20, bottom: 4, showDetail: true, brushSelect: false, filterMode: 'none' }
      ],
      xAxis: { type: 'category', data: chartDates },
      yAxis: {
        type: 'value',
        scale: true,
        axisLabel: { formatter: (value: number) => Number(value).toFixed(2) }
      },
      grid: { left: 8, right: 16, top: 32, bottom: 40, containLabel: true },
      series: [
        { name: '账户净值', type: 'line', showSymbol: false, lineStyle: { width: 1.5, color: chartInk.nav }, itemStyle: { color: chartInk.nav }, data: chartDates.map((date) => equityByDate.get(date) ?? null) },
        { name: '沪深300', type: 'line', showSymbol: false, lineStyle: { width: 1.5, type: 'dashed', color: chartInk.benchmark }, itemStyle: { color: chartInk.benchmark }, data: chartDates.map((date) => benchmarkByDate.get(date) ?? null) },
        // 只持有该股的那些交易日才有价格，断档就是「当时没持有」。不连 null：
        // 连起来会画出一段并不存在的平滑走势，看着像这只票一直持有、价格一路这样走。
        ...(overlay ? [{
          name: `${overlay.symbol}（归一）`,
          type: 'line',
          showSymbol: false,
          connectNulls: false,
          lineStyle: { width: 1.2, color: '#B7791F' },
          itemStyle: { color: '#B7791F' },
          data: chartDates.map((date) => overlayPriceByDate.get(date) ?? null)
        }] : []),
        ...markerSeries
      ]
    };
  }, [benchmarkCurve, chartDates, chartInk, equityCurve, overlay]);

  // 选中日高亮：用 action 而不是重建 option 数据，缩放就不会被重置。
  useEffect(() => {
    const chart = returnChartRef.current;
    if (!chart) return;
    chart.dispatchAction({ type: 'downplay', seriesIndex: 0 });
    const index = chartDates.indexOf(tradeDate);
    if (index >= 0) chart.dispatchAction({ type: 'highlight', seriesIndex: 0, dataIndex: index });
  }, [tradeDate, chartDates]);

  // 左右方向键移动十字星（选中的那根 K 线），一次一根。
  // 十字星挪到当前可见区间之外时，把时间轴跟着挪一根，保证它始终在画面里。
  const moveReturnCursor = useCallback((direction: -1 | 1) => {
    const chart = returnChartRef.current;
    if (!chart || chartDates.length === 0) return;
    const total = chartDates.length;
    const current = chartDates.indexOf(tradeDate);
    const base = current >= 0 ? current : (direction > 0 ? -1 : total);
    const nextIndex = Math.max(0, Math.min(base + direction, total - 1));

    const zoomOption = chart.getOption() as { dataZoom?: Array<{ start?: number; end?: number }> };
    const zoom = Array.isArray(zoomOption?.dataZoom) ? zoomOption.dataZoom[0] : undefined;
    const startPct = Number(zoom?.start ?? 0);
    const endPct = Number(zoom?.end ?? 100);
    const spanPct = Math.max(endPct - startPct, 100 / total);
    const stepPct = 100 / total;
    const startIdx = Math.round((startPct / 100) * (total - 1));
    const endIdx = Math.round((endPct / 100) * (total - 1));
    if (nextIndex < startIdx) {
      const nextStart = Math.max(0, startPct - stepPct);
      chart.dispatchAction({ type: 'dataZoom', start: nextStart, end: nextStart + spanPct });
    } else if (nextIndex > endIdx) {
      const nextStart = Math.min(100 - spanPct, startPct + stepPct);
      chart.dispatchAction({ type: 'dataZoom', start: nextStart, end: nextStart + spanPct });
    }

    chart.dispatchAction({ type: 'showTip', seriesIndex: 0, dataIndex: nextIndex });
    const date = chartDates[nextIndex];
    selectReturnDate(date);
  }, [chartDates, selectReturnDate, tradeDate]);

  const pnlGainers = useMemo(() => (pnlRows || []).filter((row) => row.pnl > 0).slice(0, 5), [pnlRows]);
  const pnlLosers = useMemo(
    () => [...(pnlRows || [])].filter((row) => row.pnl < 0).sort((a, b) => a.pnl - b.pnl).slice(0, 5),
    [pnlRows]
  );
  const pnlTreemapOption = useMemo(() => {
    const rows = pnlRows || [];
    const ranks = pnlRanks(rows);
    const totalAbsPnl = rows.reduce((sum, row) => sum + Math.abs(row.pnl), 0);
    return {
      animation: false,
      tooltip: {
        formatter: (params: { data?: PnlTreemapDatum }) => {
          const datum = params?.data;
          if (!datum) return '';
          return [
            `${datum.name} ${datum.nameLabel || ''}`.trim(),
            `盈亏：${numberOrDash(datum.pnl)}`,
            `收益率：${percentOrDash(datum.returnRate)}`,
            `成交额：${numberOrDash(datum.turnover, 0)}`,
            `成交笔数：${datum.tradeCount}`
          ].join('<br/>');
        }
      },
      series: [{
        type: 'treemap',
        roam: false,
        nodeClick: false,
        breadcrumb: { show: false },
        top: 4,
        left: 4,
        right: 4,
        bottom: 4,
        itemStyle: { borderWidth: 1, gapWidth: 1, borderColor: darkTheme ? '#0B1114' : '#FFFFFF' },
        upperLabel: { show: false },
        label: {
          show: true,
          fontSize: 11,
          lineHeight: 14,
          overflow: 'truncate',
          formatter: (params: { data?: PnlTreemapDatum }) => (
            params?.data ? `${params.data.name}\n${numberOrDash(params.data.pnl, 0)}` : ''
          )
        },
        data: rows.map((row) => {
          const style = pnlCellStyle(row.pnl, ranks.get(row.symbol) ?? 0, darkTheme);
          const share = totalAbsPnl > 0 ? Math.abs(row.pnl) / totalAbsPnl : 0;
          return {
            name: row.symbol,
            nameLabel: row.name,
            value: Math.abs(row.pnl),
            pnl: row.pnl,
            turnover: row.turnover,
            tradeCount: row.tradeCount,
            returnRate: pnlReturnRate(row),
            itemStyle: { color: style.color },
            // 面积占比过小的格子不写字，否则文字会糊成一片。
            label: { show: share >= 0.02, color: style.ink }
          };
        })
      }]
    };
  }, [darkTheme, pnlRows]);

  if (loading) return <Card loading title="回测结果" />;
  if (error) return <Card title="回测结果"><Alert type="error" showIcon message="结果加载失败" description={error} action={<Button icon={<ReloadOutlined />} onClick={loadResult}>重试</Button>} /></Card>;
  if (!result || result.status === 'persisting' || result.status === 'queued' || result.status === 'running') {
    return <Card title="回测结果"><Alert type="info" showIcon message="结果生成中" description={`回测 ${runId} 尚未完成结果持久化。`} action={<Button icon={<ReloadOutlined />} onClick={loadResult}>刷新</Button>} /></Card>;
  }
  if (result.status !== 'succeeded') {
    return <Card title="回测结果"><Alert type="error" showIcon message="回测结果不可用" description={result.errorMessage || result.errorCode || `任务状态：${result.status || '未知'}`} /></Card>;
  }

  const qualityStatusLabels = {
    passed: { text: '通过', color: 'success' },
    passed_with_warnings: { text: '有一般告警', color: 'warning' },
    blocked: { text: '阻断', color: 'error' },
    unavailable: { text: '不可用', color: 'default' }
  };
  const qualityStatusKey: QualityState['qualityStatus'] = quality?.qualityStatus || 'passed';
  const qualityStatus = qualityStatusLabels[qualityStatusKey];
  const qualityAlerts: QualityAlert[] = quality ? quality.alerts : [];
  const warningRows: ResultWarning[] = Array.isArray(result.warnings)
    ? result.warnings
    : Object.entries(result.warnings || {}).map(([code, message]) => ({ code, message }));
  const artifactRows: Array<[string, ArtifactView]> = Array.isArray(result.artifacts)
    ? result.artifacts.map((artifact, index) => [artifact?.name || `artifact-${index + 1}`, artifact as ArtifactView])
    : Object.entries(result.artifacts || {}) as Array<[string, ArtifactView]>;
  const downloadArtifact = async (name: string, artifact: ArtifactView) => {
    if (!runId || artifact.status !== 'available' || !artifact.downloadUrl) return;
    setArtifactLoading(name);
    setArtifactError('');
    try {
      const blob = await typedBacktestClient.downloadArtifact(runId, name, currentDevelopmentUserId());
      const objectUrl = URL.createObjectURL(blob);
      const anchor = document.createElement('a');
      anchor.href = objectUrl;
      anchor.download = name;
      document.body.appendChild(anchor);
      anchor.click();
      anchor.remove();
      URL.revokeObjectURL(objectUrl);
    } catch (downloadError) {
      setArtifactError(resultErrorMessage(downloadError));
    } finally {
      setArtifactLoading('');
    }
  };
  const tradeRows = tradePage?.items || [];
  const positionRows = positionSnapshot?.items || [];
  const positionTotalPages = Math.max(1, Math.ceil(positionRows.length / TRADE_PAGE_SIZE));
  const visiblePositionRows = positionRows.slice((positionPageNumber - 1) * TRADE_PAGE_SIZE, positionPageNumber * TRADE_PAGE_SIZE);
  const detailTabs = [
    {
      key: 'trades',
      label: '交易明细',
      children: (
        <div className="result-tab-content">
          <Space className="result-trade-filters" wrap>
            <Input aria-label="交易标的" placeholder="按标的筛选" value={tradeSymbol} onChange={(event) => setTradeSymbol(event.target.value)} style={{ width: 128 }} />
            <Select aria-label="交易方向" allowClear placeholder="全部方向" value={tradeSide} onChange={setTradeSide} options={[{ value: 'buy', label: '买入' }, { value: 'sell', label: '卖出' }]} style={{ width: 104 }} />
            <Button onClick={() => loadTrades()} loading={tradeLoading}>查询</Button>
            {tradeDate && <Text>成交日期：{tradeDate}</Text>}
            {tradeDate && <Button onClick={() => setTradeDate('')}>查看全部</Button>}
          </Space>
          {tradePage?.error && <Alert type="error" message={tradePage.error} />}
          <div className="result-ledger-scroll">
            <Table
              className="result-ledger result-trades"
              size="small"
              rowKey="tradeId"
              loading={tradeLoading}
              dataSource={tradeRows}
              scroll={{ x: 'max-content' }}
              locale={{ emptyText: tradeDate ? `${tradeDate} 暂无成交` : '暂无交易明细' }}
              pagination={false}
              columns={[
              {
                title: '成交时间',
                dataIndex: 'executedAt',
                render: (value: string, record: TradeRow) => (
                  <span className="result-trade-time">
                    {formatTradeDate(value)}
                    {record.side === 'buy' && <span className="result-trade-direction buy" role="img" aria-label="买入"><ArrowUpOutlined aria-hidden="true" /></span>}
                    {record.side === 'sell' && <span className="result-trade-direction sell" role="img" aria-label="卖出"><ArrowDownOutlined aria-hidden="true" /></span>}
                  </span>
                )
              },
              { title: '标的', dataIndex: 'symbol' },
              { title: '数量', dataIndex: 'quantity', align: 'right', className: 'result-num' },
              { title: '价格', dataIndex: 'price', align: 'right', className: 'result-num' },
              {
                title: '净现金流',
                dataIndex: 'netCashFlow',
                align: 'right',
                className: 'result-num',
                render: (value: number | null, record: TradeRow) => (
                  <span className={`result-trade-cashflow${record.side === 'buy' ? ' buy' : record.side === 'sell' ? ' sell' : ''}`}>
                    {numberOrDash(value)}
                  </span>
                )
              }
              ]}
            />
          </div>
          {tradePage && (tradePageNumber > 1 || tradePage.hasNext) && (
            <ResultPagination
              currentPage={tradePageNumber}
              totalPages={tradePage.hasNext ? null : tradePageNumber}
              totalSummary={tradePage.hasNext
                ? `本页 ${tradeRows.length} 条`
                : `共 ${(tradePageNumber - 1) * TRADE_PAGE_SIZE + tradeRows.length} 条`}
              loading={tradeLoading}
              onFirst={() => { void loadTrades(1); }}
              onPrevious={() => { void loadTrades(tradePageNumber - 1); }}
              onNext={() => { void loadTrades(tradePageNumber + 1); }}
              onLast={() => { void loadLastTradePage(); }}
            />
          )}
        </div>
      )
    },
    {
      key: 'positions',
      label: '持仓快照',
      children: (
        <div className="result-tab-content">
          <Space>
            <label htmlFor="position-date">日期</label>
            <DatePicker
              id="position-date"
              aria-label="持仓日期"
              placeholder="选择日期"
              format="YYYY-MM-DD"
              value={positionDate ? dayjs(positionDate) : null}
              onChange={(value) => setPositionDate(value ? value.format('YYYY-MM-DD') : '')}
              allowClear
            />
            <Button onClick={() => loadPositions()} loading={positionLoading}>查询</Button>
          </Space>
          {positionSnapshot?.capabilityMessage && <Alert type="info" message={positionSnapshot.capabilityMessage} />}
          <div className="result-ledger-scroll">
            <Table
              className="result-ledger"
              size="small"
              rowKey="symbol"
              loading={positionLoading}
              dataSource={visiblePositionRows}
              scroll={{ x: 'max-content' }}
              locale={{ emptyText: '暂无持仓' }}
              pagination={false}
              columns={[
              { title: '标的', dataIndex: 'symbol' },
              ...(positionRows.some((row) => row.name) ? [{ title: '名称', dataIndex: 'name' }] : []),
              { title: '数量', dataIndex: 'quantity', align: 'right' as const, className: 'result-num', render: (value: number | null) => quantityOrDash(value) },
              { title: '市值', dataIndex: 'marketValue', align: 'right' as const, className: 'result-num', render: (value: number | null) => numberOrDash(value, 0) },
              { title: '成本', dataIndex: 'costBasis', align: 'right' as const, className: 'result-num', render: (value: number | null) => numberOrDash(value, 0) },
              {
                title: '未实现盈亏',
                dataIndex: 'unrealizedPnl',
                align: 'right' as const,
                className: 'result-num',
                render: (value: number | null) => <span className={signedTone(value) ? `result-num ${signedTone(value)}` : 'result-num'}>{numberOrDash(value)}</span>
              },
              { title: '权重', dataIndex: 'weight', align: 'right' as const, className: 'result-num', render: (value: number | null) => percentOrDash(value) }
              ]}
            />
          </div>
          <ResultPagination
            currentPage={positionPageNumber}
            totalPages={positionTotalPages}
            totalSummary={`共 ${positionRows.length} 条`}
            loading={positionLoading}
            onFirst={() => setPositionPageNumber(1)}
            onPrevious={() => setPositionPageNumber((page) => Math.max(1, page - 1))}
            onNext={() => setPositionPageNumber((page) => Math.min(positionTotalPages, page + 1))}
            onLast={() => setPositionPageNumber(positionTotalPages)}
          />
        </div>
      )
    }
  ];
  const sdkLabel = result.runtime?.qwesdkVersion || result.runtime?.sdkVersion;
  const datasetLabel = result.runtime?.datasetManifestHash || result.runtime?.dataSetVersion;
  const imageLabel = result.runtime?.workerImageDigest;
  const hasRuntime = Boolean(sdkLabel || datasetLabel || imageLabel);
  const hasResultCharts = returnCandles.length > 0 || equityCurve.length > 0 || benchmarkCurve.length > 0;
  const curveDates = equityCurve.map((point) => point.date).filter(Boolean);
  const moreGroups: Array<[string, Array<[string, string, string, string?]>]> = [
    ['风险', [
      ['年化波动', percentOrDash(summary.annualizedVolatility), '表示净值上涨和下跌时的起伏程度。数值越高，历史收益通常越不平稳；它不区分涨跌，也不代表最终赚了还是亏了。'],
      ['下行风险', percentOrDash(summary.downsideRisk), '关注策略表现不利时的波动。数值越高，历史上的下跌起伏通常越明显；它不是未来最大亏损的预测。'],
      ['历史 VaR', percentOrDash(summary.historicalVaR), '用来感受历史较差行情下的单日损失量级。数值越负，表示这类不利情形下的损失越大；它不是最大可能亏损，实际损失可能更大。', drawdownTone(summary.historicalVaR)],
      ['历史 CVaR', percentOrDash(summary.historicalCvar), '关注历史上最差行情中的平均单日损失。数值越负，表示极端不利行情下平均损失越大；它不代表最大可能亏损，也不能限定未来损失。', drawdownTone(summary.historicalCvar)]
    ]],
    ['风险调整', [
      ['索提诺', numberOrDash(summary.sortinoRatio), '衡量策略收益相对于下跌风险是否划算。通常越高越好，表示历史收益相对于不利波动更有优势；回测时间较短时，数值可能不稳定。'],
      ['卡玛', numberOrDash(summary.calmarRatio), '把收益表现和历史最大回撤放在一起看。通常越高，表示取得这些收益时经历的最深下跌相对较小；回撤很小时数值可能偏高，不宜单独作为判断依据。'],
      ['Omega', numberOrDash(summary.omegaRatio), '比较回测中的盈利表现和亏损表现。大于 1 通常表示盈利贡献高于亏损；数值越高越有利，但也要留意收益是否集中在少数几天。'],
      ['尾部比率', numberOrDash(summary.tailRatio), '对比历史上特别好的日子和特别差的日子的幅度。大于 1 表示表现较好的一端幅度更大；它不代表整体一定盈利，也不能预测极端行情。'],
      ['收益稳定性', numberOrDash(summary.returnStability), '反映净值走势是否持续、平顺。越接近 1，历史走势越连贯；越接近 0，走势越容易偏离原有方向。走势稳定不代表收益高，也不代表没有亏损。'],
      ['超额夏普', numberOrDash(summary.excessSharpe), '衡量策略相对沪深300的超额表现是否稳定。通常越高，历史上跑赢基准的表现越稳定；接近或低于 0，说明超额表现有限或偏弱。']
    ]],
    ['相对基准', [
      ['上涨捕获', numberOrDash(summary.upCapture), '观察沪深300上涨时，策略是否跟得上。大于 1 通常表示涨幅超过基准；0 到 1 通常表示参与了上涨但涨得较少；负值表示这段上涨行情中策略整体下跌。'],
      ['下跌捕获', numberOrDash(summary.downCapture), '观察沪深300下跌时，策略的表现如何。小于 1 通常表示比基准更抗跌；大于 1 通常表示跌得更多。通常越低越有利，但也要结合上涨表现和整体收益。'],
      ['上下捕获比', numberOrDash(summary.upDownCapture), '综合观察策略在市场上涨时的参与程度和下跌时的防守表现。数值越高通常越有利，但仍需结合整体收益和最大回撤判断。']
    ]]
  ];
  return (
    <div className="result-page">
      <div className="result-toolbar">
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(`/backtests/${encodeURIComponent(runId || '')}`)}>返回运行详情</Button>
        <Space wrap>
          <Button onClick={() => navigate(`/sim?sourceBacktestRunId=${encodeURIComponent(runId || '')}`)}>进入模拟交易</Button>
          <Button onClick={() => downloadTextFile(`${runId || 'backtest'}-结果.json`, JSON.stringify(result, null, 2), 'application/json')}>下载结果 JSON</Button>
          <Button type="primary" onClick={generateReport} loading={reportLoading}>生成报告</Button>
        </Space>
      </div>
      <header className="result-heading">
        <div className="result-title-group">
          <h1>{strategyName || '回测结果'}</h1>
          <p className="result-range">
            <span>回测结果</span>
            {curveDates.length > 0 && <><span aria-hidden="true">·</span><span>{curveDates[0]} → {curveDates[curveDates.length - 1]}</span></>}
          </p>
        </div>
        <dl className="result-facts">
          <div>
            <dt>结束资产</dt>
            <dd>{numberOrDash(summary.endValue)}</dd>
          </div>
          <div>
            <dt>总收益</dt>
            <dd className={signedTone(summary.totalPnl) || undefined}>{numberOrDash(summary.totalPnl)}</dd>
          </div>
          <div>
            <dt>交易次数</dt>
            <dd>{numberOrDash(summary.tradeCount, 0)}</dd>
          </div>
        </dl>
      </header>
      {reportError && <Alert type="error" showIcon message="报告生成失败" description={reportError} action={<Button onClick={generateReport}>重试</Button>} />}
      {report?.status === 'READY' && (
        <Card
          title="报告预览"
          extra={report.content
            ? <Button icon={<DownloadOutlined />} onClick={() => downloadTextFile(`${runId || 'backtest'}-回测报告.html`, report.content || '', 'text/html;charset=utf-8')}>下载 HTML</Button>
            : null}
        >
          <Alert type="success" showIcon message="报告已生成" description={`报告校验和：${report.sha256 || '--'}`} />
          <iframe title="报告预览" srcDoc={report.content || ''} sandbox="" style={{ width: '100%', minHeight: 480, border: '1px solid #D5DCE6', marginTop: 16 }} />
        </Card>
      )}
      <div className={`result-analysis-layout${hasResultCharts ? '' : ' no-charts'}`} data-testid="result-analysis-layout">
        {hasResultCharts && (
          <div className={`result-chart-stack${returnCandles.length > 0 && (equityCurve.length > 0 || benchmarkCurve.length > 0) ? ' result-chart-stack--paired' : ''}`} data-testid="result-chart-stack">
            {returnCandles.length > 0 && (
              <section className="result-stage" aria-label="累计收益走势">
                <div
                  data-testid="return-candle-chart"
                  data-chart-group={resultChartGroup}
                  role="application"
                  aria-label="累计收益K线，左右方向键移动十字星选择日期"
                  tabIndex={0}
                  onMouseEnter={(event) => event.currentTarget.focus()}
                  onKeyDown={(event) => {
                    if (event.key === 'ArrowLeft') { event.preventDefault(); moveReturnCursor(-1); }
                    else if (event.key === 'ArrowRight') { event.preventDefault(); moveReturnCursor(1); }
                  }}
                >
                  <ResponsiveECharts
                    option={returnCandleOption}
                    syncGroup={resultChartGroup}
                    onChartReady={handleReturnChartReady}
                    style={{ height: '100%', minHeight: 320 }}
                  />
                </div>
              </section>
            )}
            {(equityCurve.length > 0 || benchmarkCurve.length > 0) && (
              <section className="result-stage result-equity-stage" aria-label="净值曲线" data-chart-group={resultChartGroup}>
                {overlay && (
                  <div className="result-overlay-bar" role="status" data-testid="result-overlay-bar">
                    <span className="result-overlay-name">
                      叠加 <b>{overlay.symbol}</b>{overlay.name ? ` ${overlay.name}` : ''}
                    </span>
                    {overlay.loading && <span className="result-overlay-note">加载中…</span>}
                    {!overlay.loading && overlay.error && (
                      <span className="result-overlay-note result-overlay-note--error">价格线加载失败：{overlay.error}</span>
                    )}
                    {!overlay.loading && !overlay.error && overlay.prices.length === 0 && (
                      <span className="result-overlay-note">本次回测没有该股的持仓快照，画不出价格线</span>
                    )}
                    {!overlay.loading && !overlay.error && overlay.prices.length > 0 && (
                      <span className="result-overlay-note">
                        价格按区间首日归一，与净值同尺度；买卖点标在该股价格线上
                        {overlay.trades.length > 0 ? `，共 ${overlay.trades.length} 笔` : '，没有成交'}
                      </span>
                    )}
                    <Button size="small" type="text" icon={<CloseOutlined />} onClick={clearOverlay} aria-label="清除叠加">清除</Button>
                  </div>
                )}
                <ResponsiveECharts
                  option={chartOption}
                  syncGroup={resultChartGroup}
                  onChartReady={connectResultCharts}
                  style={{ height: '100%', minHeight: 320 }}
                />
              </section>
            )}
          </div>
        )}
        <section className="result-sheet" ref={detailSectionRef} aria-label="交易与持仓快照" data-testid="result-details-panel">
          <Tabs activeKey={detailTab} onChange={(activeKey) => setDetailTab(activeKey as DetailTabKey)} items={detailTabs} />
        </section>
      </div>
      {pnlLoading && !pnlRows && (
        <section className="result-stage result-pnl-status" aria-label="个股盈亏分布">
          <Spin size="small" />
          <span>正在汇总个股盈亏…</span>
        </section>
      )}
      {pnlRows && pnlRows.length > 0 && (
        <section className="result-pnl-layout" aria-label="个股盈亏分布" data-testid="result-pnl-panel">
          <section className="result-stage result-pnl-treemap" aria-label="个股盈亏分布图">
            <div data-testid="result-pnl-chart">
              <ResponsiveECharts option={pnlTreemapOption} onEvents={pnlChartEvents} style={{ height: '100%', minHeight: 360 }} />
            </div>
          </section>
          <div className="result-pnl-board">
            <PnlRankList title="盈利 Top5" tone="up" rows={pnlGainers} onSelect={handlePnlSelect} />
            <PnlRankList title="亏损 Top5" tone="down" rows={pnlLosers} onSelect={handlePnlSelect} />
            {/* 图例已去掉，但截断提示要留：格子面积和颜色都只按前 4000 笔算，没这行数字会被当成全量。 */}
            {pnlTruncated && <p className="result-pnl-note">成交笔数较多，本图仅统计前 4000 笔。</p>}
          </div>
        </section>
      )}
      <section className="result-figures" aria-label="核心指标">
        <ResultFigure label="收益率" value={percentOrDash(summary.totalReturn)} note="表示策略在本次回测期间整体增长或缩水的比例。正数表示资产增长，负数表示资产减少。它反映的是这段历史表现，不代表未来结果。" tone={signedTone(summary.totalReturn)} />
        <ResultFigure label="年化收益" value={percentOrDash(summary.annualizedReturn)} note="把本次回测的表现换成一年的参考水平，方便比较不同长度的回测。回测时间较短时，这个数容易被放大，不代表未来一年一定能达到。" tone={signedTone(summary.annualizedReturn)} />
        <ResultFigure label="最大回撤" value={percentOrDash(summary.maxDrawdown)} note="表示回测期间净值从阶段高点跌到随后低点时，最深的一次下跌。数值越接近 0，历史上这次最深下跌越小；未来仍可能出现更大回撤。" tone={drawdownTone(summary.maxDrawdown)} />
        <ResultFigure label="夏普比率" value={numberOrDash(summary.sharpeRatio)} note="衡量策略取得的收益相对于净值起伏是否划算。通常越高越好；较低或为负，说明历史收益对所承担的波动补偿有限。它不能单独代表策略优劣。" />
        <ResultFigure label="区间基准" value={percentOrDash(summary.benchmarkReturn)} note="显示本次回测同期沪深300的涨跌，作为市场参照。与策略收益对照，可以看出策略在这段时间跑赢还是跑输市场。" tone={signedTone(summary.benchmarkReturn)} />
        <ResultFigure label="区间超额" value={percentOrDash(summary.excessReturn)} note="表示策略相对同期基准多出的或少掉的收益。正数表示这段时间跑赢基准，负数表示落后；它只反映本次历史区间。" tone={signedTone(summary.excessReturn)} />
        <ResultFigure label="年化 Alpha" value={percentOrDash(summary.alpha)} note="可以把它理解为：按一年尺度观察，策略在跟随沪深300涨跌之外还表现如何。正值表示历史上有额外收益，负值表示相对偏弱；短回测和基准选择都会影响它，不代表未来。" tone={signedTone(summary.alpha)} />
        <ResultFigure label="Beta" value={numberOrDash(summary.beta)} note="反映策略对沪深300涨跌的敏感程度。接近 1 表示通常同向且幅度接近；大于 1 表示对市场涨跌更敏感；0 到 1 表示敏感度较低；负值表示历史上常与市场反向。Beta 不代表收益好坏。" />
      </section>
      <details className="result-fold">
        <summary>更多指标</summary>
        <div className="result-more">
          {moreGroups.map(([title, rows]) => (
            <div className="result-metric-group" key={title}>
              <h2>{title}</h2>
              <dl>
                {rows.map(([label, value, note, tone]) => (
                  <div className="result-metric-row" key={label}>
                    <dt><MetricLabel label={label} note={note} placement="topLeft" /></dt>
                    <dd className={tone || undefined}>{value}</dd>
                  </div>
                ))}
              </dl>
            </div>
          ))}
        </div>
      </details>
      <Card title="本次风控">
        {requestSnapshot === undefined && <Text type="secondary">正在读取本次风控</Text>}
        {requestSnapshot !== undefined && (
          <Space direction="vertical" size={4}>
            {riskLines(requestSnapshot).map((line) => <Text key={line}>{line}</Text>)}
          </Space>
        )}
      </Card>
      <details className="result-fold">
        <summary>运行记录{warningRows.length > 0 ? ` · ${warningRows.length} 条告警` : ''}</summary>
        <div className="result-fold-body">
      <p className="result-run">任务 ID：{result.runId || runId}</p>
      <Card title="结果产物">
        {artifactError && <Alert type="error" showIcon message="产物下载失败" description={artifactError} />}
        {artifactRows.length === 0 ? (
          <Text type="secondary">大文件产物未启用。结果和报告仍可在本页下载。</Text>
        ) : (
          <Table
            rowKey="name"
            pagination={false}
            dataSource={artifactRows.map(([name, artifact]) => ({ name, ...artifact }))}
            columns={[
              { title: '名称', dataIndex: 'name' },
              { title: '状态', dataIndex: 'status', render: (value, row) => value || (row.available ? 'available' : '--') },
              { title: '格式', dataIndex: 'format', render: (value) => value || '--' },
              { title: '大小', dataIndex: 'sizeBytes', render: (value) => value === null || value === undefined ? '--' : `${Number(value).toLocaleString('zh-CN')} 字节` },
              { title: '过期时间', dataIndex: 'expiresAt', render: (value) => value || '--' },
              {
                title: '操作',
                key: 'action',
                render: (_value, row) => row.status === 'available' && row.downloadUrl
                  ? <Button icon={<DownloadOutlined />} loading={artifactLoading === row.name}
                      onClick={() => downloadArtifact(row.name, row)}>下载</Button>
                  : null
              }
            ]}
          />
        )}
      </Card>
      {(qualityLoading || qualityError || quality) && <Card title="数据质量" extra={quality && <Tag color={qualityStatus.color}>{qualityStatus.text}</Tag>}>
        {qualityLoading && <Text type="secondary">质量报告加载中…</Text>}
        {!qualityLoading && qualityError && <Alert type="error" showIcon message="质量报告加载失败" description={qualityError} action={<Button onClick={loadQuality}>重试质量报告</Button>} />}
        {!qualityLoading && !qualityError && quality && (
          <Space direction="vertical" style={{ width: '100%' }}>
            <Space wrap>
              <Text>数据集版本：{quality.datasetVersion || '--'}</Text>
              <Text>告警：{quality.totalCount ?? 0}</Text>
              <Text>一般：{quality.warningCount ?? 0}</Text>
              <Text>阻断：{quality.blockingCount ?? 0}</Text>
            </Space>
            {qualityAlerts.length > 0 && <Button onClick={() => setQualityExpanded((expanded) => !expanded)}>{qualityExpanded ? '收起告警' : '查看告警'}</Button>}
            {qualityExpanded && <Table
              rowKey={(row) => row.code}
              pagination={false}
              dataSource={qualityAlerts}
              columns={[
                { title: '代码', dataIndex: 'code' },
                { title: '级别', dataIndex: 'severity' },
                { title: '说明', dataIndex: 'message' },
                { title: '影响', dataIndex: 'impact', render: (value) => value || '--' },
                { title: '标的', dataIndex: 'symbols', render: (value) => Array.isArray(value) && value.length ? value.join(', ') : '--' },
                { title: '日期', dataIndex: 'dates', render: (value) => Array.isArray(value) && value.length ? value.join(', ') : '--' }
              ]}
            />}
            {qualityAlerts.length === 0 && <Text type="secondary">未发现质量告警。</Text>}
          </Space>
        )}
      </Card>}
      {hasRuntime && (
        <Card title="运行环境">
          <Descriptions size="small" column={{ xs: 1, sm: 2, md: 3 }}>
            {sdkLabel && <Descriptions.Item label="QWeSDK">{`QWeSDK ${sdkLabel}`}</Descriptions.Item>}
            {datasetLabel && <Descriptions.Item label="数据集版本"><span title={datasetLabel}>{datasetLabel.length > 24 ? shortHash(datasetLabel) : datasetLabel}</span></Descriptions.Item>}
            {imageLabel && <Descriptions.Item label="镜像摘要"><span title={imageLabel}>{shortHash(imageLabel)}</span></Descriptions.Item>}
          </Descriptions>
        </Card>
      )}
      {usage && (usage.cpuSeconds !== undefined || usage.durationMs !== undefined || usage.peakMemoryBytes !== undefined) && (
        <Card title="资源用量">
          <Descriptions size="small" column={{ xs: 1, sm: 2, md: 4 }}>
            <Descriptions.Item label="CPU 秒">{usage.cpuSeconds ?? '--'}</Descriptions.Item>
            <Descriptions.Item label="峰值内存">{bytesLabel(usage.peakMemoryBytes)}</Descriptions.Item>
            <Descriptions.Item label="运行时长">{usage.durationMs == null ? '--' : `${(Number(usage.durationMs) / 1000).toFixed(1)} 秒`}</Descriptions.Item>
            <Descriptions.Item label="输出大小">{bytesLabel(usage.outputBytes)}</Descriptions.Item>
          </Descriptions>
        </Card>
      )}
      {billing && billing.status !== 'pending' && (
        <Card title="积分结算">
          <Space direction="vertical">
            <span>状态：{billing.status === 'SETTLED' ? '已结算' : billing.status === 'REFUNDED' ? '已退款' : billing.status}</span>
            {billing.status === 'SETTLED' && <span>实际扣减：{billing.actualPoints ?? '--'}</span>}
            {billing.status === 'SETTLED' && <span>释放冻结：{billing.releasedPoints ?? '--'}</span>}
            {billing.status === 'REFUNDED' && <span>退款积分：{billing.refundedPoints ?? '--'}</span>}
          </Space>
        </Card>
      )}
      {warningRows.length > 0 && (
        <Card title="结果告警">
          <Table rowKey={(row: ResultWarning) => row.code || row.message || 'warning'} pagination={false} dataSource={warningRows} columns={[{ title: '代码', dataIndex: 'code' }, { title: '说明', dataIndex: 'message' }, { title: '级别', dataIndex: 'severity', render: (value) => value || 'warning' }]} />
        </Card>
      )}
        </div>
      </details>
    </div>
  );
}
