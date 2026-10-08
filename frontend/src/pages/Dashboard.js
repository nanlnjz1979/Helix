import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, Button, Progress, Skeleton, Tag } from 'antd';
import { DatabaseOutlined, ExperimentOutlined, PlusOutlined, ReloadOutlined, RightOutlined, RocketOutlined } from '@ant-design/icons';
import { Link } from 'react-router-dom';
import {
  typedBacktestClient,
  typedDatasetClient,
  typedFactorResearchClient,
  typedSimulatorClient,
  typedStrategyClient
} from '../services/typedHelixApi';
import './dashboard.css';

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

function timestamp(value) {
  const parsed = value ? new Date(value).getTime() : 0;
  return Number.isFinite(parsed) ? parsed : 0;
}

function formatDate(value) {
  if (!value) return '时间未知';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '时间未知';
  return date.toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false });
}

function displayStatus(status) {
  return STATUS_LABELS[status] || STATUS_LABELS[String(status || '').toLowerCase()] || status || '状态未知';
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
  return {
    id: `factor-${run.runId}`,
    type: '因子研究',
    title: run.requestSnapshot?.factorName || run.factorVersionId || `研究任务 ${run.runId}`,
    status: run.status,
    progress: run.progress,
    updatedAt: run.updatedAt || run.createdAt,
    href: `/factors?runId=${encodeURIComponent(run.runId)}`,
    detail: run.stage || '因子评价'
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

function SectionHeading({ title, href, linkLabel }) {
  return (
    <div className="dashboard-section-heading">
      <h2>{title}</h2>
      {href && <Link to={href}>{linkLabel}<RightOutlined aria-hidden="true" /></Link>}
    </div>
  );
}

function Dashboard() {
  const [snapshot, setSnapshot] = useState({
    backtests: [], factors: [], sessions: [], strategies: [], datasets: [], errors: {}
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
      typedDatasetClient.listReady()
    ]);
    if (currentRequest !== requestId.current) return;
    const keys = ['backtests', 'factors', 'sessions', 'strategies', 'datasets'];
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

      <div className="dashboard-grid">
        <section className="dashboard-section dashboard-tasks">
          <SectionHeading title="近期任务" href="/backtests" linkLabel="全部回测" />
          {loading ? <Skeleton active paragraph={{ rows: 4 }} /> : snapshot.errors.backtests && snapshot.errors.factors && snapshot.errors.sessions ? (
            <div className="dashboard-inline-error">任务数据加载失败，请重试。</div>
          ) : tasks.length === 0 ? (
            <div className="dashboard-empty">
              <strong>还没有研究任务</strong>
              <span>从策略回测或因子评价开始，任务进度和结果会显示在这里。</span>
              <Link to="/backtest">创建第一次回测<RightOutlined aria-hidden="true" /></Link>
            </div>
          ) : (
            <div className="dashboard-task-list">
              {tasks.slice(0, 8).map((task) => {
                const active = ACTIVE_STATUSES.has(String(task.status || '').toLowerCase());
                const status = String(task.status || '').toLowerCase();
                return (
                  <Link className="dashboard-task-row" to={task.href} key={task.id}>
                    <span className={`dashboard-task-mark ${active ? 'is-active' : ''}`} aria-hidden="true" />
                    <span className="dashboard-task-main">
                      <span className="dashboard-task-title"><b>{task.title}</b><small>{task.type}</small></span>
                      <span className="dashboard-task-detail">{task.detail}</span>
                    </span>
                    <span className="dashboard-task-state">
                      <Tag color={STATUS_COLORS[task.status] || STATUS_COLORS[status] || 'default'}>{displayStatus(task.status)}</Tag>
                      {active && Number.isFinite(Number(task.progress)) && <Progress percent={task.progress} size="small" showInfo={false} />}
                    </span>
                    <time>{formatDate(task.updatedAt)}</time>
                    <RightOutlined className="dashboard-row-arrow" aria-hidden="true" />
                  </Link>
                );
              })}
            </div>
          )}
          {!loading && snapshot.errors.backtests && <div className="dashboard-inline-error">回测任务暂不可用。</div>}
          {!loading && snapshot.errors.factors && <div className="dashboard-inline-error">因子研究暂不可用</div>}
          {!loading && snapshot.errors.sessions && <div className="dashboard-inline-error">模拟交易记录暂不可用。</div>}
        </section>

        <aside className="dashboard-side-column">
          <section className="dashboard-section">
            <SectionHeading title="我的策略" href="/my-strategies" linkLabel="查看全部" />
            {loading ? <Skeleton active title={false} paragraph={{ rows: 3 }} /> : snapshot.errors.strategies ? (
              <div className="dashboard-inline-error">策略列表暂不可用。</div>
            ) : snapshot.strategies.length === 0 ? (
              <div className="dashboard-compact-empty">还没有策略。<Link to="/strategy/create">新建策略</Link></div>
            ) : (
              <ul className="dashboard-simple-list">
                {snapshot.strategies.slice(0, 4).map((strategy) => (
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

          <section className="dashboard-section dashboard-data-section">
            <SectionHeading title="可用数据集" href="/data" linkLabel="数据中心" />
            {loading ? <Skeleton active title={false} paragraph={{ rows: 2 }} /> : snapshot.errors.datasets ? (
              <div className="dashboard-inline-error">数据集目录暂不可用。</div>
            ) : snapshot.datasets.length === 0 ? (
              <div className="dashboard-compact-empty">暂无可用数据集</div>
            ) : (
              <ul className="dashboard-simple-list dashboard-dataset-list">
                {snapshot.datasets.slice(0, 3).map((dataset) => (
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
        </aside>
      </div>

      {!loading && !hasErrors && (
        <div className="dashboard-refresh-note">数据来自当前账号的近期记录 · <button type="button" onClick={load}>刷新</button></div>
      )}
    </div>
  );
}

export default Dashboard;
