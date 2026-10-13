import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Card, Descriptions, Empty, Progress, Space, Tag, Typography } from 'antd';
import { ArrowLeftOutlined, ReloadOutlined, StopOutlined, RedoOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import { typedBacktestClient } from '../services/typedHelixApi';
import { BACKTEST_TERMINAL_STATUSES, useBacktestEventStream } from '../hooks/useBacktestEventStream';
import './backtestRunDetail.css';

const { Title, Text } = Typography;

function currentDevelopmentUserId() {
  try {
    const raw = localStorage.getItem('user');
    if (!raw) return undefined;
    const parsed = JSON.parse(raw);
    return parsed?.id || parsed?.userId;
  } catch {
    return undefined;
  }
}

const STATUS_LABELS = {
  created: '已创建',
  submitting: '提交中',
  queued: '排队中',
  running: '运行中',
  persisting: '结果保存中',
  cancelling: '取消处理中',
  succeeded: '已完成',
  failed: '执行失败',
  timed_out: '已超时',
  cancelled: '已取消'
};

const STAGE_LABELS = {
  submitting: '正在提交执行',
  queued: '已提交，等待 Worker',
  loading_data: '正在读取数据',
  running: '正在回测',
  persisting: '正在保存结果',
  completed: '已完成',
  failed: '执行失败',
  submission_failed: '提交失败'
};

const ACTIVE_STATUSES = new Set(['created', 'submitting', 'queued', 'running', 'persisting']);
const RETRYABLE_STATUSES = new Set(['failed', 'timed_out', 'cancelled']);
const CONNECTION_LABELS = {
  connecting: '正在连接',
  connected: '实时连接中',
  reconnecting: '正在重连',
  stopped: '实时连接已停止'
};

// Keep status comparisons stable when an older or differently configured API
// instance serializes its Java enum names in uppercase.
function normalizeRunStatus(nextRun) {
  if (!nextRun || typeof nextRun.status !== 'string') return nextRun;
  return { ...nextRun, status: nextRun.status.toLowerCase() };
}

function errorMessage(error) {
  return error?.response?.data?.message || error?.message || '运行详情加载失败';
}

function percentOrDash(value) {
  return value === null || value === undefined || Number.isNaN(Number(value))
    ? '--'
    : `${(Number(value) * 100).toFixed(2)}%`;
}

function numberOrDash(value) {
  return value === null || value === undefined || Number.isNaN(Number(value))
    ? '--'
    : Number(value).toFixed(2);
}

function formatTime(value) {
  if (!value) return '';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString('zh-CN');
}

function stageText(run) {
  const raw = run?.currentStage;
  const label = STAGE_LABELS[raw] || raw;
  if (!label) return '';
  if (raw === 'running' && run?.completedDates != null && run?.totalDates != null) {
    return `${label} · 第 ${run.completedDates}/${run.totalDates} 个交易日`;
  }
  return label;
}

function formatElapsed(createdAt, now) {
  const start = new Date(createdAt).getTime();
  if (Number.isNaN(start)) return '';
  const seconds = Math.max(0, Math.floor((now - start) / 1000));
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  const remain = seconds % 60;
  if (hours > 0) return `${hours} 小时 ${minutes} 分`;
  if (minutes > 0) return `${minutes} 分 ${remain} 秒`;
  return `${remain} 秒`;
}

function elapsedLabel(status) {
  if (status === 'queued' || status === 'submitting' || status === 'created') return '已等待';
  if (status === 'running' || status === 'persisting' || status === 'cancelling') return '已运行';
  return '';
}

export default function BacktestRunDetail() {
  const { runId } = useParams();
  const navigate = useNavigate();
  const [run, setRun] = useState(null);
  const [storedResult, setStoredResult] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [streamMessage, setStreamMessage] = useState('');
  const [actionLoading, setActionLoading] = useState(false);
  const [retryCreated, setRetryCreated] = useState(null);
  const [logPage, setLogPage] = useState({
    items: [],
    page: { nextCursor: null, hasNext: false, pageSize: 50, total: 0 }
  });
  const [logLoading, setLogLoading] = useState(true);
  const [appendingLogs, setAppendingLogs] = useState(false);
  const [logError, setLogError] = useState('');
  const [now, setNow] = useState(() => Date.now());
  const runRequestSequence = useRef(0);
  const logRequestSequence = useRef(0);

  const load = useCallback(async ({ silent = false } = {}) => {
    const requestId = runRequestSequence.current + 1;
    runRequestSequence.current = requestId;
    if (!silent) {
      setLoading(true);
      setError('');
    }
    try {
      const nextRun = await typedBacktestClient.getRun(runId, currentDevelopmentUserId());
      if (requestId === runRequestSequence.current) {
        setRun((current) => {
          const next = normalizeRunStatus(nextRun);
          if (current?.completedDates != null && next && next.completedDates == null && current.runId === next.runId) {
            return { ...next, completedDates: current.completedDates, totalDates: current.totalDates };
          }
          return next;
        });
      }
    } catch (loadError) {
      if (!silent && requestId === runRequestSequence.current) {
        setRun(null);
        setError(errorMessage(loadError));
      }
    } finally {
      if (!silent && requestId === runRequestSequence.current) setLoading(false);
    }
  }, [runId]);

  const loadResult = useCallback(async () => {
    if (!runId) return;
    try {
      const nextResult = await typedBacktestClient.getResult(runId, currentDevelopmentUserId());
      setStoredResult(nextResult?.status === 'succeeded' ? nextResult : null);
    } catch {
      setStoredResult(null);
    }
  }, [runId]);

  useEffect(() => {
    load();
  }, [load]);

  useEffect(() => {
    if (run?.status === 'succeeded') loadResult();
  }, [loadResult, run?.status]);

  const loadLogs = useCallback(async (cursor = null, append = false) => {
    if (!runId) return;
    const requestId = logRequestSequence.current + 1;
    logRequestSequence.current = requestId;
    setLogLoading(true);
    // 追加下一页时不卸载已有列表，避免页面高度骤降导致滚动位置跳回顶部。
    setAppendingLogs(Boolean(append));
    setLogError('');
    try {
      const response = await typedBacktestClient.getLogs(runId, {
        cursor: cursor || undefined,
        limit: 50
      }, currentDevelopmentUserId());
      if (requestId === logRequestSequence.current) {
        setLogPage((current) => append
          ? { ...response, items: [...(current.items || []), ...(response.items || [])] }
          : response);
      }
    } catch (loadError) {
      if (requestId === logRequestSequence.current) {
        setLogError(errorMessage(loadError));
        if (!append) setLogPage({ items: [], page: { nextCursor: null, hasNext: false, pageSize: 50, total: 0 } });
      }
    } finally {
      if (requestId === logRequestSequence.current) {
        setLogLoading(false);
        setAppendingLogs(false);
      }
    }
  }, [runId]);

  useEffect(() => {
    loadLogs();
  }, [loadLogs]);

  useEffect(() => {
    if (!run || !ACTIVE_STATUSES.has(run.status)) return undefined;
    let stopped = false;
    let timer;
    const poll = async () => {
      await load({ silent: true });
      if (!stopped) timer = window.setTimeout(poll, 2000);
    };
    timer = window.setTimeout(poll, 2000);
    return () => {
      stopped = true;
      window.clearTimeout(timer);
    };
  }, [load, run?.status]);

  const applyStreamPayload = useCallback((payload = {}, eventType) => {
    setRun((current) => {
      if (!current) return current;
      const next = { ...current };
      if (payload.status) next.status = String(payload.status).toLowerCase();
      if (payload.progress !== undefined && Number.isFinite(Number(payload.progress))) next.progress = Number(payload.progress);
      if (payload.stage) next.currentStage = String(payload.stage);
      else if (payload.currentStage !== undefined) next.currentStage = payload.currentStage;
      if (payload.completedDates !== undefined && Number.isFinite(Number(payload.completedDates))) {
        next.completedDates = Number(payload.completedDates);
      }
      if (payload.totalDates !== undefined && Number.isFinite(Number(payload.totalDates))) {
        next.totalDates = Number(payload.totalDates);
      }
      if (!payload.status && eventType && !BACKTEST_TERMINAL_STATUSES.has(eventType)) {
        const statusEvents = new Set(['created', 'submitting', 'queued', 'running', 'persisting', 'cancelling']);
        if (statusEvents.has(eventType)) next.status = eventType;
      }
      return next;
    });
  }, []);

  const handleStreamError = useCallback((streamErrorValue, meta) => {
    if (meta?.retryable) setStreamMessage('实时连接已断开，正在重连；任务仍在服务端运行。');
    else setStreamMessage(errorMessage(streamErrorValue));
  }, []);

  const handleStreamSnapshot = useCallback((payload) => {
    setStreamMessage('');
    applyStreamPayload(payload);
  }, [applyStreamPayload]);

  const appendStreamLog = useCallback((event) => {
    const payload = event?.data || {};
    const sequence = Number(event?.id);
    if (!Number.isFinite(sequence)) return;
    const level = String(payload.level || (event.type === 'error' ? 'error' : 'info')).toLowerCase();
    setLogPage((current) => {
      const items = current.items || [];
      if (items.some((item) => Number(item.sequence) === sequence)) return current;
      return {
        ...current,
        items: [...items, {
          sequence,
          level: level === 'warn' ? 'warning' : level,
          stage: payload.stage || '--',
          message: payload.message || event.type,
          occurredAt: payload.occurredAt
        }]
      };
    });
  }, []);

  const handleStreamEvent = useCallback((event) => {
    setStreamMessage('');
    applyStreamPayload(event.data, event.type);
    if (event.type === 'log' || event.type === 'error') appendStreamLog(event);
  }, [appendStreamLog, applyStreamPayload]);

  const handleStreamTerminal = useCallback((event) => {
    setStreamMessage('');
    applyStreamPayload(event.data, event.type);
    loadLogs();
  }, [applyStreamPayload, loadLogs]);

  const { connectionState } = useBacktestEventStream({
    runId,
    enabled: Boolean(run && ACTIVE_STATUSES.has(run.status)),
    onSnapshot: handleStreamSnapshot,
    onEvent: handleStreamEvent,
    onTerminal: handleStreamTerminal,
    onError: handleStreamError
  });

  const statusLabel = useMemo(() => STATUS_LABELS[run?.status] || run?.status || '未知', [run]);
  const headline = stageText(run);
  const elapsedTitle = elapsedLabel(run?.status);
  const elapsed = elapsedTitle && run?.createdAt ? formatElapsed(run.createdAt, now) : '';
  const queuedAhead = Number(run?.queuedAhead);
  const showQueue = (run?.status === 'queued' || run?.status === 'submitting')
    && run?.queuedAhead != null
    && run?.queuedAhead !== ''
    && Number.isFinite(queuedAhead);

  useEffect(() => {
    if (!elapsedTitle || !run?.createdAt) return undefined;
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [elapsedTitle, run?.createdAt]);

  const cancel = async () => {
    setActionLoading(true);
    try {
      setRun(normalizeRunStatus(await typedBacktestClient.cancelRun(runId, currentDevelopmentUserId())));
    } catch (actionError) {
      setError(errorMessage(actionError));
    } finally {
      setActionLoading(false);
    }
  };

  const retry = async () => {
    setActionLoading(true);
    setError('');
    try {
      const response = await typedBacktestClient.retryRun(
        runId,
        `web-retry-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
        currentDevelopmentUserId()
      );
      if (response?.runId) {
        navigate(`/backtests/${encodeURIComponent(response.runId)}`);
        return;
      }
      setError('重试已提交，但没有返回新的任务编号');
    } catch (actionError) {
      setError(errorMessage(actionError));
    } finally {
      setActionLoading(false);
    }
  };

  if (loading && !run) return <Card loading title="回测运行详情" />;
  if (error && !run) {
    return <Card title="回测运行详情"><Alert type="error" showIcon message="加载失败" description={error} action={<Button icon={<ReloadOutlined />} onClick={load}>重试</Button>} /></Card>;
  }

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Space wrap>
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/backtests')}>返回运行列表</Button>
        <Title level={3} style={{ margin: 0 }}>回测运行详情</Title>
        <Tag color={run?.status === 'failed' || run?.status === 'timed_out' ? 'error' : run?.status === 'succeeded' ? 'success' : 'processing'}>{statusLabel}</Tag>
        {run && ACTIVE_STATUSES.has(run.status) && <Tag color={connectionState === 'reconnecting' ? 'warning' : connectionState === 'connected' ? 'success' : 'default'}>{CONNECTION_LABELS[connectionState] || connectionState}</Tag>}
        {ACTIVE_STATUSES.has(run?.status) && run?.status !== 'cancelling' && (
          <Button danger icon={<StopOutlined />} loading={actionLoading} onClick={cancel}>取消回测</Button>
        )}
        {RETRYABLE_STATUSES.has(run?.status) && (
          <Button type="primary" icon={<RedoOutlined />} loading={actionLoading} onClick={retry}>重试回测</Button>
        )}
        {(run?.status === 'succeeded' || storedResult?.status === 'succeeded') && (
          <Button type="primary" onClick={() => navigate(`/backtests/${encodeURIComponent(runId)}/result`)}>查看结果</Button>
        )}
      </Space>
      {error && <Alert type="error" showIcon message="操作失败" description={error} />}
      {streamMessage && <Alert type={connectionState === 'reconnecting' ? 'warning' : 'error'} showIcon message={connectionState === 'reconnecting' ? '实时更新暂时不可用' : '实时连接失败'} description={streamMessage} />}
      {retryCreated && (
        <Alert
          type="success"
          showIcon
          message="已创建新的回测任务"
          description={<Space><span>新任务：<code>{retryCreated.runId}</code></span><Button size="small" onClick={() => navigate(`/backtests/${encodeURIComponent(retryCreated.runId)}`)}>查看新任务</Button></Space>}
        />
      )}
      <Card title="运行状态" extra={<Button icon={<ReloadOutlined />} onClick={() => load()} loading={loading}>刷新</Button>}>
        <Progress percent={Math.max(0, Math.min(100, Number(run?.progress || 0)))} format={(percent) => `${percent}%`} />
        {headline && <Text strong style={{ display: 'block', marginTop: 8 }}>{headline}</Text>}
        {elapsed && <Text type="secondary" style={{ display: 'block', marginTop: 4 }}>{elapsedTitle} {elapsed}</Text>}
        {showQueue && <Text type="secondary" style={{ display: 'block', marginTop: 4 }}>前面还有 {queuedAhead} 个任务</Text>}
        <Descriptions size="small" column={{ xs: 1, sm: 2, md: 3 }} style={{ marginTop: 12 }}>
          <Descriptions.Item label="任务 ID">{run?.runId || runId}</Descriptions.Item>
          <Descriptions.Item label="创建时间">{formatTime(run?.createdAt) || '--'}</Descriptions.Item>
          <Descriptions.Item label="重试次数">{run?.retryNo ?? 0}</Descriptions.Item>
          {run?.parentRunId && <Descriptions.Item label="原任务">{run.parentRunId}</Descriptions.Item>}
          {run?.strategyVersionId && <Descriptions.Item label="策略版本">{run.strategyVersionId}</Descriptions.Item>}
        </Descriptions>
      </Card>
      {storedResult?.summary && (
        <Card title="回测结果">
          <Descriptions size="small" column={{ xs: 1, sm: 2, md: 4 }}>
            <Descriptions.Item label="总收益">{storedResult.summary.totalPnl ?? '--'}</Descriptions.Item>
            <Descriptions.Item label="收益率">{percentOrDash(storedResult.summary.totalReturn)}</Descriptions.Item>
            <Descriptions.Item label="年化收益">{percentOrDash(storedResult.summary.annualizedReturn)}</Descriptions.Item>
            <Descriptions.Item label="最大回撤">{percentOrDash(storedResult.summary.maxDrawdown)}</Descriptions.Item>
            <Descriptions.Item label="夏普比率">{numberOrDash(storedResult.summary.sharpeRatio)}</Descriptions.Item>
            <Descriptions.Item label="基准收益">{percentOrDash(storedResult.summary.benchmarkReturn)}</Descriptions.Item>
            <Descriptions.Item label="超额收益">{percentOrDash(storedResult.summary.excessReturn)}</Descriptions.Item>
            <Descriptions.Item label="交易次数">{storedResult.summary.tradeCount ?? '--'}</Descriptions.Item>
          </Descriptions>
        </Card>
      )}
      {run?.status === 'failed' || run?.status === 'timed_out' ? (
        <Alert type="error" showIcon message="回测未成功" description={run.errorMessage || run.errorCode || '执行器未返回可用结果。'} />
      ) : null}
      <Card title="运行日志" extra={<Button icon={<ReloadOutlined />} onClick={() => loadLogs()} loading={logLoading}>刷新日志</Button>}>
        {logLoading && !appendingLogs && <Text type="secondary">日志加载中...</Text>}
        {!logLoading && logError && (
          <Alert
            type="error"
            showIcon
            message="日志加载失败"
            description={logError}
            action={<Button onClick={() => loadLogs()}>重试日志</Button>}
          />
        )}
        {!logLoading && !logError && logPage.items.length === 0 && <Empty description="暂无运行日志" image={Empty.PRESENTED_IMAGE_SIMPLE} />}
        {logPage.items.length > 0 && !(logLoading && !appendingLogs) && (
          <Space direction="vertical" size={8} style={{ width: '100%' }}>
            {logPage.items.map((entry) => (
              <div key={entry.sequence} className="backtest-log-entry">
                <Tag className="backtest-log-level" color={entry.level === 'error' ? 'error' : entry.level === 'warning' ? 'warning' : 'blue'}>{entry.level}</Tag>
                <Text className="backtest-log-stage" type="secondary" title={STAGE_LABELS[entry.stage] || entry.stage || '--'}>
                  {STAGE_LABELS[entry.stage] || entry.stage || '--'}
                </Text>
                <Text className="backtest-log-message">{entry.message}</Text>
                <Text className="backtest-log-time" type="secondary">
                  #{entry.sequence}{entry.occurredAt ? ` · ${formatTime(entry.occurredAt)}` : ''}
                </Text>
              </div>
            ))}
          </Space>
        )}
        {!logLoading && !logError && logPage.page?.hasNext && (
          <Button style={{ marginTop: 12 }} loading={appendingLogs} onClick={() => loadLogs(logPage.page.nextCursor, true)}>
            加载下一页日志
          </Button>
        )}
      </Card>
      {run?.status === 'cancelling' && <Text type="secondary">取消请求已提交，执行器确认后任务才会进入“已取消”。</Text>}
    </Space>
  );
}
