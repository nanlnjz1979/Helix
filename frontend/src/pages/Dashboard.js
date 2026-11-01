import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Progress, Skeleton, Tag } from 'antd';
import { DatabaseOutlined, ExperimentOutlined, PlusOutlined, ReloadOutlined, RightOutlined, RocketOutlined } from '@ant-design/icons';
import { Link } from 'react-router-dom';
import ReactECharts from 'echarts-for-react';
import {
  typedBacktestClient,
  typedDatasetClient,
  typedEntitlementClient,
  typedFactorResearchClient,
  typedSimulatorClient,
  typedStrategyClient
} from '../services/typedHelixApi';
import useThemePreference from '../theme/useThemePreference';
import './dashboard.css';
import { directionTone, formatAmount, formatCount, formatSignedAmount } from '../utils/format';

const ACTIVE_STATUSES = new Set(['created', 'submitting', 'queued', 'running', 'persisting', 'cancelling']);
const STATUS_LABELS = {
  created: '已创建', submitting: '提交中', queued: '排队中', running: '运行中',
  persisting: '保存结果', cancelling: '取消中', succeeded: '已完成',
  failed: '失败', timed_out: '已超时', cancelled: '已取消',
  CREATED: '已创建', RUNNING: '运行中', PAUSED: '已暂停', STOPPED: '已停止'
};
const STATUS_COLORS = {
  running: 'processing', queued: 'blue', submitting: 'blue', created: 'default',
  persisting: 'blue', cancelling: 'orange', succeeded: 'success', failed: 'error',
  timed_out: 'error', cancelled: 'default', RUNNING: 'processing', PAUSED: 'warning',
  CREATED: 'default', STOPPED: 'default'
};
// 任务左侧状态点：绿=完成、红=失败、蓝=进行中、琥珀=排队、灰=已取消
const STATUS_TONES = {
  succeeded: 'ok', completed: 'ok', success: 'ok',
  failed: 'err', timed_out: 'err', error: 'err',
  running: 'run', persisting: 'run', processing: 'run',
  queued: 'wait', submitting: 'wait', created: 'wait', cancelling: 'wait', paused: 'wait',
  cancelled: 'idle', stopped: 'idle', idle: 'idle'
};
// 因子研究：进行中的阶段用中文，终态回退到分析类型标签，避免把英文 stage 直接透传
const STAGE_LABELS = {
  pending: '待开始', created: '待开始', queued: '排队中', running: '运行中',
  evaluating: '评价中', cancelling: '取消中'
};
const ANALYSIS_LABELS = { portfolio_backtest: '组合回测', factor_evaluation: '因子评价' };

function timestamp(value) {
  const parsed = value ? new Date(value).getTime() : 0;
  return Number.isFinite(parsed) ? parsed : 0;
}

// 数字格式化统一走 utils/format.js，避免同屏出现多种记法。
const money = formatAmount;
const signedMoney = formatSignedAmount;
const signedTone = directionTone;
/** 积分类计数：整数不补小数位，与金额的 money() 区分。 */
const count = formatCount;

function formatDate(value) {
  if (!value) return '时间未知';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '时间未知';
  return date.toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false });
}

function displayStatus(status) {
  return STATUS_LABELS[status] || STATUS_LABELS[String(status || '').toLowerCase()] || status || '状态未知';
}

function statusTone(status) {
  return STATUS_TONES[String(status || '').toLowerCase()] || 'idle';
}

function normalizeBacktest(run) {
  const status = String(run.status || '').toLowerCase();
  const strategyName = run.strategyName || run.requestSnapshot?.strategyName || '未命名策略';
  return {
    id: `backtest-${run.runId}`,
    type: '回测',
    title: strategyName,
    status,
    progress: run.progress,
    updatedAt: run.createdAt,
    href: status === 'succeeded' ? `/backtests/${encodeURIComponent(run.runId)}/result` : `/backtests/${encodeURIComponent(run.runId)}`,
    detail: run.requestSnapshot?.dateRange?.start && run.requestSnapshot?.dateRange?.end
      ? `${run.requestSnapshot.dateRange.start} 至 ${run.requestSnapshot.dateRange.end}`
      : '回测运行'
  };
}

function normalizeFactorRun(run) {
  const stage = String(run.stage || '').toLowerCase();
  return {
    id: `factor-${run.runId}`,
    type: '因子研究',
    title: run.requestSnapshot?.factorName || run.factorVersionId || `研究任务 ${run.runId}`,
    status: run.status,
    progress: run.progress,
    updatedAt: run.updatedAt || run.createdAt,
    href: `/factors?runId=${encodeURIComponent(run.runId)}`,
    detail: STAGE_LABELS[stage] || ANALYSIS_LABELS[run.analysisType] || '因子评价'
  };
}

function normalizeSession(session) {
  const status = String(session.status || '').toUpperCase();
  return {
    id: `sim-${session.id}`,
    type: '模拟交易',
    title: session.sourceStrategyName || '模拟交易会话',
    status,
    updatedAt: session.updatedAt,
    href: `/sim/${encodeURIComponent(session.id)}`,
    detail: session.asofDate ? `运行至 ${session.asofDate}` : '模拟交易会话'
  };
}

function rowsFrom(settled, key, normalize) {
  if (settled.status !== 'fulfilled') return [];
  const rows = key ? settled.value?.[key] : settled.value;
  return Array.isArray(rows) ? rows.map(normalize) : [];
}

/** 面板统一标题栏：标题 + 可选右侧提示与入口链接。 */
function PanelHead({ title, hint, href, linkLabel }) {
  return (
    <header className="dash-panel-head">
      <h2>{title}</h2>
      <div className="dash-panel-head-right">
        {hint ? <span className="dash-panel-hint">{hint}</span> : null}
        {href ? <Link to={href}>{linkLabel}<RightOutlined aria-hidden="true" /></Link> : null}
      </div>
    </header>
  );
}

/**
 * 走势图配色：跟随明暗主题，避免硬编码浅色在夜间不可读。
 *
 * 净值线固定用深蓝，不再随涨跌在绿/红之间切换 ——
 * 依据设计文档「深蓝为策略净值，灰色为基准，红色填充/线条为回撤」。
 * 净值是一条曲线，涨跌是数字方向，两者本就不该共用颜色。
 *
 * echarts 画在 canvas 上，读不到 CSS 变量，所以这里从
 * theme/tokens.css 的 --hx-chart-* 令牌取计算值，保证令牌是唯一来源。
 */
function chartPalette(dark) {
  const read = (name, fallback) => {
    if (typeof window === 'undefined') return fallback;
    const value = window.getComputedStyle(document.documentElement).getPropertyValue(name).trim();
    return value || fallback;
  };
  const equity = read('--hx-chart-equity', dark ? '#69b1ff' : '#1677ff');
  const baseline = read('--hx-chart-baseline', dark ? '#5C6B7A' : '#98A6B3');
  return {
    line: equity,
    axis: read('--hx-muted', dark ? '#9AACAE' : '#5C6B7A'),
    axisLine: read('--hx-line', dark ? '#26353A' : '#D5DCE6'),
    split: dark ? '#1F2C31' : '#E7ECF1',
    baseline,
    tooltipBg: dark ? '#EDF5F3' : '#1A2332',
    tooltipText: dark ? '#111A1E' : '#ffffff',
    // 面积填充用净值色的低透明度版本，canvas 里不能用 CSS 变量拼 rgba。
    area: dark
      ? ['rgba(105,177,255,0.22)', 'rgba(105,177,255,0.02)']
      : ['rgba(22,119,255,0.14)', 'rgba(22,119,255,0.01)']
  };
}

/** 资产走势折线：以初始资金为虚线基准，纵轴按数据范围取整避免重复刻度。 */
function buildEquityOption(points, baseline, dark) {
  const dates = points.map((point) => point.date);
  const values = points.map((point) => Number(point.totalAssets));
  const palette = chartPalette(dark);
  const pool = baseline > 0 ? [...values, baseline] : values;
  const low = Math.min(...pool);
  const high = Math.max(...pool);
  const span = Math.max(high - low, Math.abs(high) * 0.01, 1);
  const min = low - span * 0.2;
  const max = high + span * 0.2;
  const range = max - min;
  const formatAxis = (value) => {
    const number = Number(value);
    if (!Number.isFinite(number)) return '';
    if (Math.abs(number) >= 100000000) return `${(number / 100000000).toFixed(2)}亿`;
    const decimals = range < 200000 ? 2 : range < 2000000 ? 1 : 0;
    return `${(number / 10000).toFixed(decimals)}万`;
  };
  return {
    animationDuration: 420,
    grid: { left: 2, right: 12, top: 14, bottom: 2, containLabel: true },
    tooltip: {
      trigger: 'axis',
      confine: true,
      backgroundColor: palette.tooltipBg,
      borderWidth: 0,
      padding: [6, 10],
      textStyle: { color: palette.tooltipText, fontSize: 12 },
      valueFormatter: (value) => money(value)
    },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: dates,
      axisLabel: { color: palette.axis, fontSize: 11, hideOverlap: true, margin: 10, formatter: (value) => String(value).slice(5) },
      axisLine: { lineStyle: { color: palette.axisLine } },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      min,
      max,
      splitNumber: 4,
      axisLabel: { color: palette.axis, fontSize: 11, margin: 8, formatter: formatAxis },
      splitLine: { lineStyle: { color: palette.split, type: 'dashed' } }
    },
    series: [{
      type: 'line',
      smooth: 0.2,
      showSymbol: values.length < 16,
      symbolSize: 5,
      lineStyle: { width: 2, color: palette.line },
      itemStyle: { color: palette.line },
      areaStyle: {
        color: {
          type: 'linear',
          x: 0, y: 0, x2: 0, y2: 1,
          colorStops: [
            { offset: 0, color: palette.area[0] },
            { offset: 1, color: palette.area[1] }
          ]
        }
      },
      markLine: baseline > 0 ? {
        silent: true,
        symbol: 'none',
        lineStyle: { color: palette.baseline, type: 'dashed', width: 1 },
        data: [{ yAxis: baseline }]
      } : undefined,
      data: values
    }]
  };
}

function CapitalPanel({ capital, loading, errored }) {
  const positive = Number(capital?.totalPnl) >= 0;
  return (
    <section className="dash-panel dash-capital" aria-label="模拟资金账户">
      <PanelHead title="模拟资金账户" href="/sim" linkLabel="模拟交易" />
      {loading ? (
        <Skeleton active paragraph={{ rows: 3 }} />
      ) : errored || !capital ? (
        <div className="dash-inline-error">资金账户暂不可用。</div>
      ) : (
        <>
          <div className="dash-capital-body">
            <div className="dash-capital-figure">
              <span className="dash-capital-value">{money(capital.totalAssets)}</span>
              <span className={`dash-capital-delta ${positive ? 'is-up' : 'is-down'}`}>
                {signedMoney(capital.totalPnl)}
                <em>{(Number(capital.totalReturnRate) * 100).toFixed(2)}%</em>
              </span>
            </div>
            <p className="dash-capital-caption">总资产</p>
            <dl className="dash-capital-metrics">
              <div><dt>可用余额</dt><dd>{money(capital.cashBalance)}</dd></div>
              <div><dt>已占用</dt><dd>{money(capital.allocated)}</dd></div>
              <div><dt>已实现盈亏</dt><dd className={signedTone(capital.realizedPnl)}>{signedMoney(capital.realizedPnl)}</dd></div>
              <div><dt>浮动盈亏</dt><dd className={signedTone(capital.unrealizedPnl)}>{signedMoney(capital.unrealizedPnl)}</dd></div>
            </dl>
          </div>
        </>
      )}
    </section>
  );
}

function CurvePanel({ curve, capital, loading, errored }) {
  const { theme } = useThemePreference();
  const dark = theme === 'dark';
  const points = useMemo(() => curve?.points || [], [curve]);
  const baseline = Number(curve?.initialCapital ?? capital?.initialCapital ?? 0);
  const option = useMemo(() => buildEquityOption(points, baseline, dark), [points, baseline, dark]);
  const baselineLabel = baseline > 0 ? `${(baseline / 10000).toLocaleString('zh-CN', { maximumFractionDigits: 0 })} 万` : '';
  return (
    <section className="dash-panel dash-curve" aria-label="总资产走势">
      <PanelHead title="总资产走势" hint={curve?.days ? `近 ${curve.days} 日` : null} />
      {loading ? (
        <Skeleton active paragraph={{ rows: 2 }} />
      ) : errored ? (
        <div className="dash-inline-error">走势暂不可用。</div>
      ) : points.length > 1 ? (
        <>
          <div className="dash-curve-plot">
            <ReactECharts option={option} style={{ height: '100%', width: '100%' }} opts={{ renderer: 'canvas' }} />
          </div>
          {baselineLabel ? <p className="dash-curve-note">虚线为初始资金 {baselineLabel}</p> : null}
        </>
      ) : (
        <div className="dash-curve-empty">暂无走势，完成模拟划拨或推进后将显示在这里。</div>
      )}
    </section>
  );
}

function PointsPanel({ points, loading, errored }) {
  return (
    <section className="dash-panel dash-points" aria-label="积分账户">
      <PanelHead title="积分账户" href="/credits" linkLabel="积分与权益" />
      {loading ? (
        <Skeleton active title={false} paragraph={{ rows: 2 }} />
      ) : errored || !points ? (
        <div className="dash-inline-error">积分账户暂不可用。</div>
      ) : (
        <>
          <div className="dash-points-figure">
            <span className="dash-points-value">{count(points.availableBalance)}</span>
            {points.currencyCode ? <span className="dash-points-unit">{points.currencyCode}</span> : null}
          </div>
          <p className="dash-points-caption">可用积分</p>
          <dl className="dash-points-metrics">
            <div><dt>冻结积分</dt><dd>{count(points.heldBalance)}</dd></div>
            <div><dt>已过期积分</dt><dd>{count(points.expiredBalance)}</dd></div>
          </dl>
        </>
      )}
    </section>
  );
}

function TasksPanel({ tasks, loading, errors }) {
  const allFailed = errors.backtests && errors.factors && errors.sessions;
  return (
    <section className="dash-panel dash-tasks" aria-label="近期任务">
      <PanelHead title="近期任务" href="/backtests" linkLabel="全部回测" />
      {loading ? (
        <Skeleton active paragraph={{ rows: 5 }} />
      ) : allFailed ? (
        <div className="dash-inline-error">任务数据加载失败，请重试。</div>
      ) : tasks.length === 0 ? (
        <div className="dash-empty">
          <strong>还没有研究任务</strong>
          <span>从策略回测或因子评价开始，任务进度和结果会显示在这里。</span>
          <Link to="/backtest">创建第一次回测<RightOutlined aria-hidden="true" /></Link>
        </div>
      ) : (
        <ul className="dash-task-list">
          {tasks.slice(0, 6).map((task) => {
            const active = ACTIVE_STATUSES.has(String(task.status || '').toLowerCase());
            const status = String(task.status || '').toLowerCase();
            return (
              <li key={task.id}>
                <Link className="dash-task" to={task.href}>
                  <span className={`dash-task-dot tone-${statusTone(task.status)}`} aria-hidden="true" />
                  <span className="dash-task-body">
                    <span className="dash-task-title"><b>{task.title}</b><em>{task.type}</em></span>
                    <span className="dash-task-meta">{task.detail}</span>
                  </span>
                  <span className="dash-task-status">
                    <Tag color={STATUS_COLORS[task.status] || STATUS_COLORS[status] || 'default'}>{displayStatus(task.status)}</Tag>
                    {active && Number.isFinite(Number(task.progress)) ? <Progress percent={task.progress} size="small" showInfo={false} /> : null}
                  </span>
                  <time className="dash-task-time">{formatDate(task.updatedAt)}</time>
                  <RightOutlined className="dash-task-arrow" aria-hidden="true" />
                </Link>
              </li>
            );
          })}
        </ul>
      )}
      {!loading && errors.backtests && <div className="dash-inline-error">回测任务暂不可用。</div>}
      {!loading && errors.factors && <div className="dash-inline-error">因子研究暂不可用</div>}
      {!loading && errors.sessions && <div className="dash-inline-error">模拟交易记录暂不可用。</div>}
    </section>
  );
}

function StrategyPanel({ strategies, loading, errored }) {
  return (
    <section className="dash-panel dash-strategies" aria-label="我的策略">
      <PanelHead title="我的策略" href="/my-strategies" linkLabel="查看全部" />
      {loading ? (
        <Skeleton active title={false} paragraph={{ rows: 3 }} />
      ) : errored ? (
        <div className="dash-inline-error">策略列表暂不可用。</div>
      ) : strategies.length === 0 ? (
        <div className="dash-empty"><span>还没有策略。</span><Link to="/strategy/create">新建策略<RightOutlined aria-hidden="true" /></Link></div>
      ) : (
        <ul className="dash-list">
          {strategies.slice(0, 4).map((strategy) => (
            <li key={strategy.id}>
              <Link to={`/strategy/edit/${encodeURIComponent(strategy.id)}`}>
                <span><b>{strategy.name || '未命名策略'}</b><small>{formatDate(strategy.updatedAt)}</small></span>
                <Tag color={strategy.status === 'active' ? 'success' : 'default'}>{strategy.status === 'active' ? '已启用' : strategy.status === 'draft' ? '草稿' : '已归档'}</Tag>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function DatasetPanel({ datasets, loading, errored }) {
  return (
    <section className="dash-panel dash-datasets" aria-label="可用数据集">
      <PanelHead title="可用数据集" href="/data" linkLabel="数据中心" />
      {loading ? (
        <Skeleton active title={false} paragraph={{ rows: 2 }} />
      ) : errored ? (
        <div className="dash-inline-error">数据集目录暂不可用。</div>
      ) : datasets.length === 0 ? (
        <div className="dash-empty"><span>暂无可用数据集</span></div>
      ) : (
        <ul className="dash-list dash-dataset-list">
          {datasets.slice(0, 3).map((dataset) => (
            <li key={`${dataset.id}:${dataset.version}`}>
              <Link to="/data">
                <span><b><DatabaseOutlined aria-hidden="true" /> {dataset.displayName || dataset.name || dataset.id}</b><small>版本 {dataset.version}</small></span>
                <Tag color={dataset.qualityStatus === 'ready' ? 'success' : 'warning'}>{dataset.qualityStatus === 'ready' ? '就绪' : dataset.qualityStatus || '未知'}</Tag>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function Dashboard() {
  const [snapshot, setSnapshot] = useState({
    backtests: [], factors: [], sessions: [], strategies: [], datasets: [],
    capital: null, equityCurve: null, points: null, errors: {}
  });
  const [loading, setLoading] = useState(true);
  const requestId = useRef(0);

  const load = useCallback(async () => {
    const currentRequest = requestId.current + 1;
    requestId.current = currentRequest;
    setLoading(true);
    const results = await Promise.allSettled([
      typedBacktestClient.listRuns({ pageSize: 10 }),
      typedFactorResearchClient.listRuns(),
      typedSimulatorClient.listSessions(),
      typedStrategyClient.list(10),
      typedDatasetClient.listReady(),
      typedSimulatorClient.getCapitalAccount(),
      typedSimulatorClient.getCapitalEquityCurve(90),
      typedEntitlementClient.getPointsAccount()
    ]);
    if (currentRequest !== requestId.current) return;
    const keys = ['backtests', 'factors', 'sessions', 'strategies', 'datasets', 'capital', 'equityCurve', 'points'];
    const errors = {};
    results.forEach((result, index) => {
      if (result.status === 'rejected') errors[keys[index]] = result.reason;
    });
    setSnapshot({
      backtests: rowsFrom(results[0], 'items', normalizeBacktest),
      factors: rowsFrom(results[1], null, normalizeFactorRun),
      sessions: rowsFrom(results[2], 'items', normalizeSession),
      strategies: rowsFrom(results[3], 'items', (strategy) => strategy),
      datasets: rowsFrom(results[4], 'items', (dataset) => dataset),
      capital: results[5].status === 'fulfilled' ? results[5].value : null,
      equityCurve: results[6].status === 'fulfilled' ? results[6].value : null,
      points: results[7].status === 'fulfilled' ? results[7].value : null,
      errors
    });
    setLoading(false);
  }, []);

  useEffect(() => {
    load();
    return () => { requestId.current += 1; };
  }, [load]);

  const tasks = [...snapshot.backtests, ...snapshot.factors, ...snapshot.sessions]
    .sort((left, right) => timestamp(right.updatedAt) - timestamp(left.updatedAt));
  const hasErrors = Object.keys(snapshot.errors).length > 0;

  return (
    <div className="research-dashboard">
      <header className="dashboard-header">
        <div>
          <h1>研究工作台</h1>
          <p>查看近期研究进度，继续你的量化工作。</p>
        </div>
        <div className="dashboard-actions">
          <Button icon={<PlusOutlined />} href="/strategy/create">新建策略</Button>
          <Button type="primary" icon={<RocketOutlined />} href="/backtest">开始回测</Button>
          <Button icon={<ExperimentOutlined />} href="/factors">因子研究</Button>
        </div>
      </header>

      {hasErrors && (
        <Alert
          className="dashboard-load-alert"
          type="warning"
          showIcon
          message="部分工作台数据暂不可用"
          description="可用内容仍会显示；检查服务连接后重试。"
          action={<Button size="small" icon={<ReloadOutlined />} onClick={load} aria-label="重试工作台数据">重试</Button>}
        />
      )}

      <div className="dashboard-board">
        <CapitalPanel capital={snapshot.capital} loading={loading} errored={Boolean(snapshot.errors.capital)} />
        <CurvePanel
          curve={snapshot.equityCurve}
          capital={snapshot.capital}
          loading={loading}
          errored={Boolean(snapshot.errors.equityCurve)}
        />
        <TasksPanel tasks={tasks} loading={loading} errors={snapshot.errors} />
        <PointsPanel points={snapshot.points} loading={loading} errored={Boolean(snapshot.errors.points)} />
        <StrategyPanel strategies={snapshot.strategies} loading={loading} errored={Boolean(snapshot.errors.strategies)} />
        <DatasetPanel datasets={snapshot.datasets} loading={loading} errored={Boolean(snapshot.errors.datasets)} />
      </div>

      {!loading && !hasErrors && (
        <div className="dashboard-refresh-note">数据来自当前账号的近期记录 · <button type="button" onClick={load}>刷新</button></div>
      )}
    </div>
  );
}

export default Dashboard;
