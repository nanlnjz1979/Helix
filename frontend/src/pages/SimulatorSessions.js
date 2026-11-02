import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Card, Collapse, Empty, InputNumber, Modal, Select, Space, Tabs, Tag, Timeline, Tooltip, Typography, message, theme } from 'antd';
import Table from '../components/SkeletonTable';
import { ArrowLeftOutlined, PlayCircleOutlined, PauseCircleOutlined, PlusOutlined, ReloadOutlined, StepForwardOutlined, StopOutlined } from '@ant-design/icons';
import ReactECharts from 'echarts-for-react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { typedBacktestClient, typedSimulatorClient } from '../services/typedHelixApi';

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
  DATASET_NOT_READY: '该日行情未就绪，补齐数据后再重试',
  GATEWAY_SUBMIT_FAILED: '执行网关提交失败，请稍后重试',
  ADVANCE_IN_FLIGHT: '该日推进仍在进行中',
  SIM_DAY_ADVANCE_FAILED: '日推进失败'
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
 * 下一个工作日（UTC 日期，只跳周末）。
 *
 * 这是给「推进到最新」做的预估值：Helix 后端没有对外暴露交易日历，前端拿不到
 * 法定节假日，只能按工作日近似。实际推进多少个交易日由后端按行情判定，
 * 因此界面文案必须说「约」，不能把它当成交易日历真值。
 */
export function nextWeekday(isoDate) {
  if (!isoDate) return null;
  const date = new Date(`${isoDate}T00:00:00Z`);
  do {
    date.setUTCDate(date.getUTCDate() + 1);
  } while (date.getUTCDay() === 0 || date.getUTCDay() === 6);
  return date.toISOString().slice(0, 10);
}

function resolveNextTradeDate(session) {
  if (!session) return null;
  if (!session.asofDate) return session.startDate || null;
  return nextWeekday(session.asofDate);
}

/**
 * 可推进到的最晚交易日。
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

/** Inclusive weekday count from next trade date through latest complete, capped by maxDays. */
export function previewCatchUp(session, maxDays = 20) {
  const from = resolveNextTradeDate(session);
  const latest = resolveLatestComplete(session);
  if (!from || !latest || from > latest) {
    return { from, to: latest, days: 0 };
  }
  let days = 0;
  let cursor = from;
  let to = from;
  while (cursor <= latest && days < maxDays) {
    days += 1;
    to = cursor;
    cursor = nextWeekday(cursor);
  }
  return { from, to, days };
}

function advanceErrorHint(errorCode) {
  if (!errorCode) return '';
  return ADVANCE_ERROR_HINT[errorCode] || errorCode;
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

/** 按分配额正负决定盈亏文字颜色（涨绿跌红，与权益曲线同口径）。 */
function pnlType(value) {
  const number = Number(value);
  if (!Number.isFinite(number) || number === 0) return 'secondary';
  return number > 0 ? 'success' : 'danger';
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
function MetricBlock({ label, value, valueType, hint }) {
  return (
    <div style={{ minWidth: 140 }}>
      <Text type="secondary" style={{ fontSize: 12 }}>{label}</Text>
      <Title level={4} style={{ margin: '2px 0 0' }}>
        <Text type={valueType || undefined} style={{ fontSize: 'inherit' }}>{value}</Text>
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
            valueType={pnlType(totalPnl)}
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
  // 资金账户：新建会话的启动资金从这里的可用余额划拨
  const [capitalAccount, setCapitalAccount] = useState(null);
  const [capitalAmount, setCapitalAmount] = useState(null);
  // 资金流水（划拨/结算），用于对账
  const [capitalLedger, setCapitalLedger] = useState([]);
  const [ledgerLoading, setLedgerLoading] = useState(false);
  const [selectedSessionIds, setSelectedSessionIds] = useState([]);
  const [bulkLoading, setBulkLoading] = useState(false);
  const [bulkResult, setBulkResult] = useState(null);
  const sourceBacktestRunId = searchParams.get('sourceBacktestRunId') || '';

  const loadCapital = useCallback(async () => {
    try {
      setCapitalAccount(await typedSimulatorClient.getCapitalAccount());
    } catch {
      setCapitalAccount(null);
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
  }, [navigate, setSearchParams, capitalAmount, capitalTooLarge, availableBalance]);

  useEffect(() => {
    if (!sourceBacktestRunId) {
      return undefined;
    }
    let alive = true;
    setCreating(true);
    setError('');
    createSessionOnce(sourceBacktestRunId)
      .then((session) => {
        if (!alive) return;
        message.success('模拟会话已创建');
        setSearchParams({});
        navigate(`/sim/${encodeURIComponent(session.id)}`, { replace: true });
      })
      .catch((err) => {
        if (!alive) return;
        setError(err?.message || '创建失败');
        message.error(err?.message || '创建失败');
        setSearchParams({});
      })
      .finally(() => {
        if (alive) setCreating(false);
      });
    return () => {
      alive = false;
      setCreating(false);
    };
  }, [sourceBacktestRunId, navigate, setSearchParams]);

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
      title="创建模拟会话"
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
          disabled={!selectedRunId || capitalTooLarge}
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
            dataSource={items}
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
                render: (_, row) => {
                  const position = positionBySession.get(row.id);
                  if (!position || position.pnl == null) return '--';
                  const allocated = Number(position.allocated) || 0;
                  const ratio = allocated > 0 ? Number(position.pnl) / allocated : null;
                  return (
                    <div>
                      <Text type={pnlType(position.pnl)}>{moneyDelta(position.pnl) ?? '--'}</Text>
                      {ratio != null ? (
                        <div><Text type={pnlType(position.pnl)} style={{ fontSize: 12 }}>
                          {moneyPercent(ratio, { signed: true })}
                        </Text></div>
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

function SimulatorSessionDetail({ sessionId }) {
  const navigate = useNavigate();
  const [session, setSession] = useState(null);
  const [positions, setPositions] = useState([]);
  const [trades, setTrades] = useState([]);
  const [riskEvents, setRiskEvents] = useState([]);
  const [equityCurve, setEquityCurve] = useState([]);
  const [advanceHistory, setAdvanceHistory] = useState([]);
  const [historyPage, setHistoryPage] = useState(1);
  const [historyHasNext, setHistoryHasNext] = useState(false);
  const [historyLoadingMore, setHistoryLoadingMore] = useState(false);
  const [selectedTradeDate, setSelectedTradeDate] = useState(null);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [advance, setAdvance] = useState(null);
  const [catchUpJob, setCatchUpJob] = useState(null);
  const [cashBeforeAdvance, setCashBeforeAdvance] = useState(null);
  const [error, setError] = useState('');
  const [detailTab, setDetailTab] = useState('positions');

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
        typedSimulatorClient.listAdvances(sessionId, 1, 50)
      ]);
      setSession(nextSession);
      setPositions(nextPositions?.items || []);
      setTrades(nextTrades?.items || []);
      setRiskEvents(nextRisk?.items || []);
      const curveItems = nextCurve?.items || [];
      const historyItems = nextHistory?.items || [];
      setEquityCurve(curveItems);
      setAdvanceHistory(historyItems);
      setHistoryPage(nextHistory?.page || 1);
      setHistoryHasNext(Boolean(nextHistory?.hasNext));
      const latestDate = curveItems[curveItems.length - 1]?.tradeDate || nextSession?.asofDate;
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
        setCatchUpJob(next);
        if (!['QUEUED', 'RUNNING'].includes(next.status)) await load();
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
  const nextTradeDate = useMemo(() => resolveNextTradeDate(session), [session]);
  const catchUpPreview = useMemo(() => previewCatchUp(session, 20), [session]);
  const dayTradeCount = useMemo(() => {
    if (!advance?.tradeDate) return 0;
    return trades.filter((row) => dayKey(row.executedAt) === dayKey(advance.tradeDate)
      || dayKey(row.tradeDate) === dayKey(advance.tradeDate)).length;
  }, [advance, trades]);
  const cashDelta = useMemo(() => {
    if (cashBeforeAdvance == null || session?.cash == null) return null;
    if (!advance || advance.status !== 'SUCCEEDED') return null;
    return Number(session.cash) - Number(cashBeforeAdvance);
  }, [cashBeforeAdvance, session, advance]);
  const selectedEquity = useMemo(() => equityCurve.find((point) => point.tradeDate === selectedTradeDate),
    [equityCurve, selectedTradeDate]);
  const selectedAdvance = useMemo(() => advanceHistory.find((row) => row.tradeDate === selectedTradeDate),
    [advanceHistory, selectedTradeDate]);
  // 点曲线选日期：处理器身份必须固定。onEvents 每次渲染换一个对象，echarts-for-react
  // 会重新绑定事件、连带重建图表，推进轮询每 1.5 秒就把用户的 dataZoom 缩放重置一次。
  // 用 ref 取最新的权益点，处理器本身用空依赖钉死。
  const equityCurveRef = useRef(equityCurve);
  equityCurveRef.current = equityCurve;
  const equityChartEvents = useMemo(() => ({
    click: (event) => {
      const point = equityCurveRef.current[event.dataIndex];
      if (point?.tradeDate) setSelectedTradeDate(point.tradeDate);
    }
  }), []);

  const equityOption = useMemo(() => ({
    animation: false,
    color: ['#188a76'],
    grid: { left: 66, right: 24, top: 24, bottom: 64 },
    tooltip: {
      trigger: 'axis',
      valueFormatter: (value) => money(value)
    },
    xAxis: { type: 'category', boundaryGap: false, data: equityCurve.map((point) => point.tradeDate) },
    yAxis: { type: 'value', scale: true, axisLabel: { formatter: (value) => Number(value).toLocaleString('zh-CN') } },
    dataZoom: [{ type: 'inside' }, { type: 'slider', height: 18, bottom: 12 }],
    series: [{
      name: '总权益',
      type: 'line',
      smooth: false,
      showSymbol: equityCurve.length < 80,
      symbolSize: 7,
      lineStyle: { width: 2 },
      areaStyle: { opacity: 0.08 },
      data: equityCurve.map((point) => point.totalValue)
    }]
  }), [equityCurve]);

  const loadEarlierHistory = async () => {
    setHistoryLoadingMore(true);
    try {
      const next = await typedSimulatorClient.listAdvances(sessionId, historyPage + 1, 50);
      setAdvanceHistory((rows) => [...rows, ...(next?.items || [])]);
      setHistoryPage(next?.page || historyPage + 1);
      setHistoryHasNext(Boolean(next?.hasNext));
    } catch (err) {
      message.error(err?.message || '加载更早推进记录失败');
    } finally {
      setHistoryLoadingMore(false);
    }
  };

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
      // 这是工作日估算，不含法定节假日：真正的交易日由后端推进时按行情判定，
      // 所以文案只能说「约」，不能说死「共 N 个交易日」。
      content: `预计推进 ${catchUpPreview.from} → ${catchUpPreview.to}（约 ${catchUpPreview.days} 个工作日，不含法定节假日；实际以交易日历为准，单次最多 20 日）。`,
      okText: '开始推进',
      cancelText: '取消',
      onOk: () => runAction('已提交推进到最新', async () => {
        const accepted = await typedSimulatorClient.createCatchUpJob(sessionId, 20);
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
              {strategyRange || '—'} · <code>{session?.id}</code>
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
      <Text type="secondary">模拟不等于真实交易 · 纸面撮合，不接券商</Text>
      {error && <Alert type="error" showIcon message={error} />}

      <Card styles={{ body: { paddingBlock: 20 } }} title={null}>
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          <Space wrap size="large" style={{ justifyContent: 'space-between', width: '100%' }}>
            <div>
              <Text type="secondary">已推进至</Text>
              <Title level={2} style={{ margin: '4px 0 0', letterSpacing: 0.5 }}>
                {session?.asofDate || '尚未推进'}
              </Title>
            </div>
            <div style={{ textAlign: 'right' }}>
              <Text type="secondary">现金</Text>
              <Title level={3} style={{ margin: '4px 0 0' }}>{money(session?.cash)}</Title>
              {cashDelta != null ? (
                <Text type={cashDelta < 0 ? 'danger' : cashDelta > 0 ? 'success' : 'secondary'}>
                  较推进前 {moneyDelta(cashDelta)}
                </Text>
              ) : (
                <Text type="secondary">初始 {money(session?.initialCapital)}</Text>
              )}
            </div>
          </Space>
          <Space wrap size="large">
            <Text>模拟开始日 <Text strong>{session?.startDate || '—'}</Text></Text>
            <Text>
              下一交易日{' '}
              <Text strong>{nextTradeDate || '—'}</Text>
              {!session?.asofDate && session?.startDate ? '（首次推进）' : ''}
            </Text>
            {advanceInFlight ? (
              <Tag color="processing">正在推进 {advance.tradeDate}…</Tag>
            ) : null}
          </Space>
          {session?.status === 'RUNNING' ? (
            <Space wrap>
              <Button
                type="primary"
                icon={<StepForwardOutlined />}
                loading={actionLoading}
                disabled={advanceInFlight || catchUpInFlight}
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
                disabled={advanceInFlight || catchUpInFlight}
                onClick={confirmCatchUp}
              >
                推进到最新
              </Button>
            </Space>
          ) : session?.status === 'CREATED' || session?.status === 'PAUSED' ? (
            <Space direction="vertical" size={8}>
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
            </Space>
          ) : (
            <Text type="secondary">会话已停止，日期不再前进。</Text>
          )}
          {catchUpJob ? (
            <Space direction="vertical" size={4}>
              <Text>已完成 {catchUpJob.completedDays}/{catchUpJob.requestedDays} 日</Text>
              {catchUpJob.currentTradeDate ? (
                <Text type="secondary">当前交易日 {catchUpJob.currentTradeDate}</Text>
              ) : null}
              {catchUpJob.stopReason ? (
                <Text type={catchUpJob.status === 'FAILED' ? 'danger' : 'secondary'}>
                  停止原因 {catchUpJob.stopReason}
                </Text>
              ) : null}
              {catchUpJob.status === 'FAILED' && session?.status === 'RUNNING' ? (
                <Button loading={actionLoading} onClick={confirmCatchUp}>重试追赶</Button>
              ) : null}
            </Space>
          ) : null}
        </Space>
      </Card>

      <Card title="本次推进">
        {!advance ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={
              session?.status === 'CREATED' || session?.status === 'PAUSED'
                ? '点上方「启动并推进一天」，结果会出现在这里'
                : session?.status === 'RUNNING'
                  ? '点上方「推进一天」，结果会出现在这里'
                  : '会话已停止，无新的推进结果'
            }
          />
        ) : (
          <Space direction="vertical" size={8} style={{ width: '100%' }}>
            <Space wrap>
              <Text strong>交易日 {advance.tradeDate}</Text>
              <StatusTag status={advance.status} />
            </Space>
            {advanceInFlight ? (
              <Text type="secondary">正在执行日推进，约每 1.5 秒自动刷新状态…</Text>
            ) : null}
            {advance.status === 'SUCCEEDED' ? (
              <>
                <Text>
                  已完成 {advance.tradeDate}，当日成交 {dayTradeCount} 笔
                  {cashDelta != null ? `，现金 ${money(session?.cash)}（${moneyDelta(cashDelta)}）` : ''}。
                </Text>
                <Button type="link" style={{ paddingInline: 0 }} onClick={() => setDetailTab('trades')}>
                  查看成交
                </Button>
              </>
            ) : null}
            {advance.status === 'FAILED' ? (
              <>
                <Alert
                  type="error"
                  showIcon
                  message={advance.errorCode || '推进失败'}
                  description={advanceErrorHint(advance.errorCode) || '请刷新后重试'}
                />
                {session?.status === 'RUNNING' ? (
                  <Button
                    loading={actionLoading}
                    onClick={() => runAction(
                      '已重新提交推进',
                      () => typedSimulatorClient.createAdvance(sessionId, {}),
                      { trackCash: true }
                    )}
                  >
                    重试这一天
                  </Button>
                ) : null}
              </>
            ) : null}
          </Space>
        )}
      </Card>

      <Card title="权益曲线与推进历史">
        {equityCurve.length ? (
          <ReactECharts
            option={equityOption}
            style={{ height: 300, width: '100%' }}
            onEvents={equityChartEvents}
          />
        ) : (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无完整估值的权益点" />
        )}
        <Space wrap size="large" style={{ marginBlock: 8 }}>
          <Text>查看日期 <Text strong>{selectedTradeDate || '—'}</Text></Text>
          {selectedEquity ? (
            <>
              <Text>总权益 <Text strong>{money(selectedEquity.totalValue)}</Text></Text>
              <Text>现金 <Text strong>{money(selectedEquity.cash)}</Text></Text>
              <Text>持仓市值 <Text strong>{money(selectedEquity.positionValue)}</Text></Text>
              {selectedEquity.dailyReturn != null ? (
                <Text>日收益 <Text strong>{(Number(selectedEquity.dailyReturn) * 100).toFixed(2)}%</Text></Text>
              ) : null}
            </>
          ) : selectedAdvance?.status === 'SUCCEEDED' ? (
            <Text type="warning">该日缺少完整收盘估值，未生成权益点</Text>
          ) : selectedAdvance?.status === 'FAILED' ? (
            <Text type="danger">该日推进失败，账户未更新：{advanceErrorHint(selectedAdvance.errorCode) || selectedAdvance.errorCode}</Text>
          ) : null}
        </Space>
        <Timeline
          items={advanceHistory.map((row) => {
            const tradeCount = Number(row.resultSummary?.dayTradeCount || 0);
            return {
              color: row.status === 'SUCCEEDED' ? 'green' : row.status === 'FAILED' ? 'red' : 'blue',
              children: (
                <Space wrap>
                  <Button
                    type={selectedTradeDate === row.tradeDate ? 'primary' : 'link'}
                    size="small"
                    aria-label={`${row.tradeDate} ${tradeCount} 笔成交`}
                    onClick={() => setSelectedTradeDate(row.tradeDate)}
                  >
                    {row.tradeDate}
                  </Button>
                  <StatusTag status={row.status} />
                  {row.status === 'SUCCEEDED' ? <Text type="secondary">{tradeCount} 笔成交</Text> : null}
                  {row.status === 'SUCCEEDED' && row.resultSummary?.valuationComplete === false
                    ? <Text type="warning">估值不完整</Text> : null}
                  {row.status === 'FAILED' ? <Text type="danger">{advanceErrorHint(row.errorCode) || row.errorCode || '推进失败'}</Text> : null}
                </Space>
              )
            };
          })}
        />
        {historyHasNext ? (
          <Button loading={historyLoadingMore} onClick={loadEarlierHistory}>加载更早推进记录</Button>
        ) : null}
      </Card>

      <Collapse
        ghost
        items={[{
          key: 'tech',
          label: '技术信息',
          children: (
            <Space direction="vertical" size={4}>
              <Text type="secondary">会话 ID <code>{session?.id}</code></Text>
              <Text type="secondary">
                绑定回测{' '}
                <Link to={`/backtests/${encodeURIComponent(session?.sourceBacktestRunId || '')}`}>
                  {session?.sourceBacktestRunId}
                </Link>
              </Text>
              <Text type="secondary">状态版本 {session?.portfolioStateVersion}</Text>
              <Text type="secondary">QWeSDK {session?.qwesdkVersion}</Text>
              {advance?.id ? <Text type="secondary">advanceId={advance.id}</Text> : null}
            </Space>
          )
        }]}
      />

      <Card>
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
                  locale={{
                    emptyText: session?.asofDate ? '已推进但暂无持仓' : '尚未推进，暂无持仓'
                  }}
                  columns={[
                    { title: '标的', dataIndex: 'symbol' },
                    { title: '数量', dataIndex: 'quantity' },
                    { title: '成本', dataIndex: 'avgCost', render: money },
                    {
                      title: '市值',
                      dataIndex: 'marketValue',
                      render: (value) => value == null ? <Text type="warning">估值缺失</Text> : money(value)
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
                    { title: '方向', dataIndex: 'side' },
                    { title: '数量', dataIndex: 'quantity' },
                    { title: '价格', dataIndex: 'price', render: money }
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
                    { title: '级别', dataIndex: 'severity' },
                    { title: '内容', dataIndex: 'message' },
                    { title: '时间', dataIndex: 'createdAt', render: (value) => value ? String(value).replace('T', ' ').slice(0, 19) : '—' }
                  ]}
                />
              )
            }
          ]}
        />
      </Card>
    </Space>
  );
}
