import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Collapse, Empty, Modal, Select, Space, Tabs, Tag, Timeline, Typography, message } from 'antd';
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

/** Next calendar weekday after isoDate (UTC date parts). */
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

function resolveLatestComplete(session) {
  const dataset = session?.dataset || {};
  return dataset.latestCompleteTradingDate || dataset.coverageEnd || null;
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
  return `${name} · ${run.id} · ${dates}`;
}

function formatDateRange(range) {
  if (range.start && range.end) return `${range.start} ~ ${range.end}`;
  return '';
}

/** Dedupe auto-create when React Strict Mode remounts the effect. */
const autoCreateInflight = new Map();

function createSessionOnce(sourceBacktestRunId) {
  let pending = autoCreateInflight.get(sourceBacktestRunId);
  if (!pending) {
    pending = typedSimulatorClient.createSession({
      sourceBacktestRunId,
      agreementVersion: SIM_AGREEMENT_VERSION
    }).finally(() => {
      autoCreateInflight.delete(sourceBacktestRunId);
    });
    autoCreateInflight.set(sourceBacktestRunId, pending);
  }
  return pending;
}

function StatusTag({ status }) {
  return <Tag color={STATUS_COLOR[status] || 'default'}>{statusLabel(status)}</Tag>;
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
  const [searchParams, setSearchParams] = useSearchParams();
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [creating, setCreating] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [succeededRuns, setSucceededRuns] = useState([]);
  const [runsLoading, setRunsLoading] = useState(false);
  const [selectedRunId, setSelectedRunId] = useState('');
  const [selectedSessionIds, setSelectedSessionIds] = useState([]);
  const [bulkLoading, setBulkLoading] = useState(false);
  const [bulkResult, setBulkResult] = useState(null);
  const sourceBacktestRunId = searchParams.get('sourceBacktestRunId') || '';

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

  const stopAutoCreate = useCallback(() => {
    setCreating(false);
    setSearchParams({});
  }, [setSearchParams]);

  const createFromBacktest = useCallback(async (runId) => {
    if (!runId) {
      message.warning('请选择一次成功回测');
      return;
    }
    setCreating(true);
    setError('');
    try {
      const session = await createSessionOnce(runId);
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
  }, [navigate, setSearchParams]);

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
      setBulkResult({ succeeded: results.length - failed.length, failed });
      setSelectedSessionIds([]);
      await load();
    } finally {
      setBulkLoading(false);
    }
  };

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
          <Button onClick={load} icon={<ReloadOutlined />} loading={loading || creating}>刷新</Button>
        </Space>
      </Space>
      {creating && (
        <Alert
          type="info"
          showIcon
          message="正在创建模拟会话…"
          action={<Button size="small" onClick={stopAutoCreate}>取消</Button>}
        />
      )}
      {error && <Alert type="error" showIcon message={error} action={<Button onClick={load}>重试</Button>} />}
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
        </Space>
      ) : null}
      {bulkResult ? (
        <Alert
          type={bulkResult.failed.length ? 'warning' : 'success'}
          showIcon
          message={`${bulkResult.succeeded} 个成功，${bulkResult.failed.length} 个失败`}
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
              getCheckboxProps: (row) => ({
                disabled: !['CREATED', 'PAUSED', 'RUNNING'].includes(row.status)
                  || (selectedSessionIds.length >= 20 && !selectedSessionIds.includes(row.id))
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
                width: 140,
                render: (value) => value || '尚未推进'
              },
              {
                title: '现金',
                dataIndex: 'cash',
                width: 140,
                render: money
              },
              {
                title: '更新时间',
                dataIndex: 'updatedAt',
                width: 180,
                render: (value) => value ? String(value).replace('T', ' ').slice(0, 19) : '—'
              }
            ]}
          />
        )}
      </Card>
      <Modal
        title="创建模拟会话"
        open={createOpen}
        onCancel={() => setCreateOpen(false)}
        onOk={() => createFromBacktest(selectedRunId)}
        okText="创建并进入"
        confirmLoading={creating}
        okButtonProps={{ disabled: !selectedRunId }}
        destroyOnHidden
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
          options={succeededRuns.map((run) => ({ value: run.id, label: backtestLabel(run) }))}
          notFoundContent={runsLoading ? '加载中…' : '暂无成功回测，请先完成一次回测'}
        />
      </Modal>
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
      content: `将推进 ${catchUpPreview.from} → ${catchUpPreview.to}（共 ${catchUpPreview.days} 个交易日，单次最多 20 日）。`,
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
            onEvents={{
              click: (event) => {
                const point = equityCurve[event.dataIndex];
                if (point?.tradeDate) setSelectedTradeDate(point.tradeDate);
              }
            }}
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
