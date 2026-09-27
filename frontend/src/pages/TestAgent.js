import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  CheckCircleOutlined,
  CloseCircleOutlined,
  LoadingOutlined,
  PauseCircleOutlined,
  PlayCircleOutlined,
  StopOutlined,
  WarningOutlined
} from '@ant-design/icons';
import './TestAgent.css';

const DEFAULT_BASE = '/api/test-agent';
const PROFILE_OPTIONS = [
  { value: 'quick', label: 'Quick 本地回归' },
  { value: 'business', label: 'Business 真实业务' },
  { value: 'admin', label: 'Admin 用户管理' },
  { value: 'release', label: 'Release 发布门禁' },
  { value: 'full', label: 'Full 全量验收' }
];
const DOMAIN_OPTIONS = [
  ['frontend', '前端'], ['api', 'API'], ['permissions', '权限'], ['business', '业务'],
  ['data', '数据'], ['runtime', '运行环境'], ['security', '安全'], ['performance', '性能']
];
const ROLE_OPTIONS = [['anonymous', '未登录'], ['user', '普通用户'], ['admin', '管理员'], ['business', '业务测试账号']];

export function resolveTestAgentBaseUrl({ injectedEnv = {}, browserBase = '', processEnv = {} } = {}) {
  return (
    processEnv.REACT_APP_TEST_AGENT_BASE_URL
    || injectedEnv.VITE_TEST_AGENT_BASE_URL
    || injectedEnv.REACT_APP_TEST_AGENT_BASE_URL
    || browserBase
    || DEFAULT_BASE
  ).replace(/\/+$/, '');
}

function baseUrl() {
  const injectedEnv = typeof globalThis !== 'undefined' ? globalThis.__HELIX_RUNTIME_ENV__ || {} : {};
  const processEnv = typeof process !== 'undefined' ? process.env || {} : {};
  const browserBase = typeof window !== 'undefined' ? window.__HELIX_TEST_AGENT_BASE_URL__ || '' : '';
  return resolveTestAgentBaseUrl({ injectedEnv, browserBase, processEnv });
}

function statusLabel(status) {
  return {
    CREATED: '已创建', PLANNING: '制定计划', WAITING_CONFIRMATION: '等待确认',
    RUNNING: '执行中', PAUSED: '已暂停', NEEDS_NEXT_STEP: '选择下一步', PASSED: '通过',
    FAILED: '失败', BLOCKED: '已阻断', CANCELLED: '已取消', QUEUED: '排队中'
  }[status] || '未开始';
}

function statusIcon(status) {
  if (status === 'PASSED') return <CheckCircleOutlined />;
  if (status === 'FAILED') return <CloseCircleOutlined />;
  if (status === 'BLOCKED') return <WarningOutlined />;
  if (status === 'PAUSED') return <PauseCircleOutlined />;
  if (status === 'RUNNING' || status === 'PLANNING') return <LoadingOutlined spin />;
  return null;
}

function investigationStatus(status) {
  return ['CREATED', 'PLANNING', 'WAITING_CONFIRMATION', 'RUNNING', 'PAUSED', 'NEEDS_NEXT_STEP'].includes(status);
}

export default function TestAgent() {
  const [mode, setMode] = useState('question');
  const [profile, setProfile] = useState('quick');
  const [question, setQuestion] = useState('');
  const [wizard, setWizard] = useState({ domain: 'business', module: '策略', role: 'user', scope: 'related', environment: 'local' });
  const [investigation, setInvestigation] = useState(null);
  const [investigationEvents, setInvestigationEvents] = useState([]);
  const [hypotheses, setHypotheses] = useState([]);
  const [evidence, setEvidence] = useState([]);
  const [actionResults, setActionResults] = useState({});
  const [conclusion, setConclusion] = useState(null);
  const [confirmation, setConfirmation] = useState(null);
  const [investigationReadOnly, setInvestigationReadOnly] = useState(false);
  const [run, setRun] = useState(null);
  const [events, setEvents] = useState([]);
  const [logs, setLogs] = useState([]);
  const [error, setError] = useState('');
  const eventSourceRef = useRef(null);
  const investigationSourceRef = useRef(null);
  const lastInvestigationSequence = useRef(0);

  const running = run && ['QUEUED', 'RUNNING'].includes(run.status);
  const investigationRunning = investigation && investigationStatus(investigation.status);
  const suites = useMemo(() => Object.values(run?.suites || {}), [run]);

  useEffect(() => () => {
    eventSourceRef.current?.close();
    investigationSourceRef.current?.close();
  }, []);

  const applyEvent = (event) => {
    setEvents((current) => [...current.slice(-399), event]);
    if (event.type === 'output' || event.type === 'log') {
      setLogs((current) => [...current.slice(-299), {
        stream: event.stream || 'stdout', text: event.text || event.message || '', timestamp: event.timestamp
      }]);
    }
    setRun((current) => {
      const next = current || { runId: event.runId, profile, status: 'RUNNING', suites: {} };
      const nextRun = { ...next };
      if (event.type === 'plan-ready') {
        nextRun.suites = Object.fromEntries((event.suiteIds || []).map((suiteId) => [suiteId, { suiteId, status: 'QUEUED' }]));
      }
      if (event.type === 'environment-finished') nextRun.environment = event;
      if (event.type === 'suite-updated' && event.suiteId) {
        nextRun.suites = {
          ...nextRun.suites,
          [event.suiteId]: {
            ...(nextRun.suites?.[event.suiteId] || {}), ...(event.suite || {}), suiteId: event.suiteId,
            label: event.label || event.suite?.label || nextRun.suites?.[event.suiteId]?.label || event.suiteId,
            status: event.status || event.suite?.status || nextRun.suites?.[event.suiteId]?.status || 'QUEUED'
          }
        };
      }
      if (event.type === 'run-finished') {
        nextRun.status = event.status; nextRun.counts = event.counts; nextRun.reportRoot = event.reportRoot;
      }
      if (event.type === 'run-failed') { nextRun.status = 'FAILED'; nextRun.error = event.error; }
      return nextRun;
    });
  };

  const applyInvestigationEvent = (event) => {
    if (!event || (investigation?.investigationId && event.investigationId !== investigation.investigationId)) return;
    if (event.sequence && event.sequence <= lastInvestigationSequence.current) return;
    if (event.sequence) lastInvestigationSequence.current = event.sequence;
    setInvestigationEvents((current) => [...current.slice(-499), event]);
    setInvestigation((current) => ({ ...(current || {}), investigationId: event.investigationId, status: event.status || current?.status || 'RUNNING' }));
    if (event.actionId) {
      setActionResults((current) => ({
        ...current,
        [event.actionId]: {
          ...(current[event.actionId] || {}),
          actionId: event.actionId,
          toolId: event.toolId || current[event.actionId]?.toolId,
          status: event.status || current[event.actionId]?.status,
          summary: event.summary || current[event.actionId]?.summary,
          error: event.error || current[event.actionId]?.error,
          evidenceId: event.evidenceId || current[event.actionId]?.evidenceId,
          assertion: event.assertion || current[event.actionId]?.assertion
        }
      }));
    }
    if (event.type === 'hypothesis-created' && event.hypothesis) setHypotheses((current) => [...current.filter((item) => item.id !== event.hypothesis.id), event.hypothesis]);
    if (event.type === 'hypothesis-updated' && event.hypothesis) setHypotheses((current) => [...current.filter((item) => item.id !== event.hypothesis.id), event.hypothesis]);
    if (event.type === 'evidence-added' && event.evidence) setEvidence((current) => [...current.filter((item) => item.evidenceId !== event.evidence.evidenceId), event.evidence]);
    if (event.type === 'conclusion-updated' && event.conclusion) setConclusion(event.conclusion);
    if (event.type === 'confirmation-required') setConfirmation({ ...(event.confirmation || {}), token: event.token, toolId: event.toolId, summary: event.summary });
    if (event.type === 'confirmation-approved') setConfirmation(null);
    if (event.type === 'investigation-finished') {
      setInvestigation((current) => ({ ...current, status: event.status }));
      if (event.conclusion) setConclusion(event.conclusion);
    }
  };

  const hydrateInvestigation = (state) => {
    setInvestigation(state);
    setInvestigationEvents(state.events || []);
    setHypotheses(state.hypotheses || []);
    setEvidence(state.evidence || []);
    setConclusion(state.conclusion || null);
    setInvestigationReadOnly(['PASSED', 'FAILED', 'BLOCKED', 'CANCELLED'].includes(state.status));
    lastInvestigationSequence.current = Math.max(0, ...(state.events || []).map((event) => Number(event.sequence || 0)));
    const actions = {};
    for (const event of state.events || []) {
      if (!event.actionId) continue;
      actions[event.actionId] = { ...(actions[event.actionId] || {}), actionId: event.actionId, toolId: event.toolId, status: event.status, summary: event.summary, error: event.error, evidenceId: event.evidenceId, assertion: event.assertion };
    }
    setActionResults(actions);
  };

  useEffect(() => {
    const investigationId = typeof window !== 'undefined' ? new URLSearchParams(window.location.search).get('investigation') : null;
    if (!investigationId) return undefined;
    let cancelled = false;
    fetch(`${baseUrl()}/investigations/${encodeURIComponent(investigationId)}`)
      .then(async (response) => {
        const body = await response.json();
        if (!response.ok) throw new Error(body.message || '无法读取历史调查');
        if (!cancelled) {
          hydrateInvestigation(body);
          connectInvestigation(investigationId);
        }
      })
      .catch((requestError) => { if (!cancelled) setError(requestError.message); });
    return () => { cancelled = true; };
  }, []);

  const connectInvestigation = (investigationId) => {
    investigationSourceRef.current?.close();
    const source = new EventSource(`${baseUrl()}/investigations/${encodeURIComponent(investigationId)}/events`);
    source.onmessage = (message) => {
      try { applyInvestigationEvent(JSON.parse(message.data)); } catch { setError('收到无法解析的调查事件'); }
    };
    source.onerror = () => {
      if (investigationStatus(investigation?.status)) setError('调查事件连接中断，可刷新页面查看当前状态');
    };
    investigationSourceRef.current = source;
  };

  const startInvestigation = async () => {
    setError(''); setInvestigationEvents([]); setHypotheses([]); setEvidence([]); setActionResults({}); setConclusion(null); setConfirmation(null); setInvestigationReadOnly(false);
    lastInvestigationSequence.current = 0;
    const payload = mode === 'question'
      ? { source: 'QUESTION', question, profile }
      : { source: 'WIZARD', wizard, profile };
    if (mode === 'question' && !question.trim()) { setError('请先描述要调查的问题'); return; }
    try {
      const response = await fetch(`${baseUrl()}/investigations`, {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(payload)
      });
      const body = await response.json();
      if (!response.ok) throw new Error(body.message || '无法启动调查');
      setInvestigation({ investigationId: body.investigationId, status: body.status || 'CREATED', profile });
      connectInvestigation(body.investigationId);
    } catch (requestError) {
      setInvestigation((current) => (current ? { ...current, status: 'FAILED' } : null));
      setError(requestError.message);
    }
  };

  const investigationAction = async (action, actionId = null) => {
    if (!investigation?.investigationId) return;
    try {
      const body = action === 'confirm' ? { token: confirmation?.token } : action === 'retry' ? { actionId } : {};
      const response = await fetch(`${baseUrl()}/investigations/${encodeURIComponent(investigation.investigationId)}/${action}`, {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body)
      });
      const result = await response.json();
      if (!response.ok) throw new Error(result.message || '调查操作失败');
      if (result.status) setInvestigation((current) => ({ ...current, status: result.status }));
      if (action === 'confirm') setConfirmation(null);
    } catch (requestError) { setError(requestError.message); }
  };

  const failedActions = Object.values(actionResults).filter((item) => item.status === 'FAILED');

  const start = async () => {
    setError(''); setEvents([]); setLogs([]); setRun({ profile, status: 'QUEUED', suites: {} });
    try {
      const response = await fetch(`${baseUrl()}/runs`, {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ profile, diagnose: true })
      });
      const body = await response.json();
      if (!response.ok) throw new Error(body.message || '无法启动测试');
      setRun((current) => ({ ...current, runId: body.runId, status: body.status }));
      const source = new EventSource(`${baseUrl()}/runs/${encodeURIComponent(body.runId)}/events`);
      source.onmessage = (message) => { try { applyEvent(JSON.parse(message.data)); } catch { setError('收到无法解析的测试事件'); } };
      source.onerror = () => { if (run?.status === 'RUNNING') setError('测试事件连接中断，可刷新状态或查看报告'); };
      eventSourceRef.current = source;
    } catch (requestError) { setRun((current) => ({ ...current, status: 'FAILED' })); setError(requestError.message); }
  };

  const cancel = async () => {
    if (!run?.runId) return;
    await fetch(`${baseUrl()}/runs/${encodeURIComponent(run.runId)}/cancel`, { method: 'POST' });
    setRun((current) => ({ ...current, status: 'CANCELLED' }));
  };

  const activeStatus = investigation?.status || run?.status;
  return (
    <main className="test-agent-page">
      <header className="test-agent-header">
        <div>
          <p className="test-agent-eyebrow">HELIX QUALITY CONTROL</p>
          <h1>测试 Agent</h1>
          <p className="test-agent-subtitle">把问题拆成假设、验证动作和可追溯证据。</p>
        </div>
        <div className={`agent-status agent-status-${String(activeStatus || 'IDLE').toLowerCase()}`}>
          {statusIcon(activeStatus)} <span>{statusLabel(activeStatus)}</span>
        </div>
      </header>

      <section className="investigation-workbench" aria-label="交互式调查">
        <div className="agent-mode-tabs" role="tablist" aria-label="调查模式">
          <button type="button" role="tab" aria-selected={mode === 'question'} className={mode === 'question' ? 'is-active' : ''} onClick={() => setMode('question')}>问题驱动</button>
          <button type="button" role="tab" aria-selected={mode === 'wizard'} className={mode === 'wizard' ? 'is-active' : ''} onClick={() => setMode('wizard')}>向导模式</button>
        </div>
        <div className="investigation-form">
          {mode === 'question' ? (
            <label className="question-field">问题描述
              <textarea aria-label="问题描述" value={question} onChange={(event) => setQuestion(event.target.value)} placeholder="例如：策略页面点击“策略”后显示列表加载失败" disabled={investigationRunning} />
            </label>
          ) : (
            <div className="wizard-fields">
              <label>测试领域<select value={wizard.domain} onChange={(event) => setWizard({ ...wizard, domain: event.target.value })}>{DOMAIN_OPTIONS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
              <label>页面或模块<input value={wizard.module} onChange={(event) => setWizard({ ...wizard, module: event.target.value })} /></label>
              <label>用户角色<select value={wizard.role} onChange={(event) => setWizard({ ...wizard, role: event.target.value })}>{ROLE_OPTIONS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
              <label>测试范围<select value={wizard.scope} onChange={(event) => setWizard({ ...wizard, scope: event.target.value })}><option value="single">单项检查</option><option value="related">相关场景</option><option value="profile">Profile</option><option value="full">全量验收</option></select></label>
            </div>
          )}
          <div className="investigation-form-actions">
            <label>Profile<select value={profile} onChange={(event) => setProfile(event.target.value)} disabled={investigationRunning}>{PROFILE_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}</select></label>
            <button type="button" className="agent-primary-button" onClick={startInvestigation} disabled={investigationRunning}><PlayCircleOutlined aria-hidden="true" /> 开始调查</button>
            <button type="button" className="agent-secondary-button" onClick={() => investigationAction('pause')} disabled={!investigationRunning}><PauseCircleOutlined aria-hidden="true" /> 暂停</button>
            <button type="button" className="agent-secondary-button" onClick={() => investigationAction('stop')} disabled={!investigationRunning}><StopOutlined aria-hidden="true" /> 停止</button>
          </div>
        </div>
      </section>

      {confirmation && <section className="agent-confirmation" role="alert"><div><strong>需要人工确认</strong><span>{confirmation.summary || '该操作可能修改数据或消耗资源。'}</span></div><button type="button" className="agent-primary-button" onClick={() => investigationAction('confirm')} disabled={!confirmation.token}>确认执行</button></section>}
      {error && <div className="agent-alert" role="alert">{error}</div>}

      {investigation && <section className="investigation-grid">
        <div className="agent-panel investigation-plan-panel"><div className="agent-panel-heading"><div><h2>当前假设</h2><span>{hypotheses.length} 个假设，按证据更新</span></div><span className="investigation-id">{investigation.investigationId}</span></div><div className="hypothesis-list">{hypotheses.length === 0 ? <div className="agent-empty-state">计划生成后会显示待验证假设。</div> : hypotheses.map((item) => <div className="hypothesis-row" key={item.id}><div><strong>{item.statement}</strong><span>{item.id}</span></div><b className={`hypothesis-${String(item.status).toLowerCase()}`}>{Math.round((item.confidence || 0) * 100)}%</b></div>)}</div></div>
        <div className="agent-panel conclusion-panel"><div className="agent-panel-heading"><div><h2>结论</h2><span>随证据实时更新</span></div></div>{conclusion ? <div className="conclusion-content"><strong>根因</strong><p>{conclusion.rootCause}</p><span>置信度 {Math.round((conclusion.confidence || 0) * 100)}%</span></div> : <div className="agent-empty-state">调查完成后显示根因、影响范围和建议。</div>}</div>
        <div className="agent-panel investigation-timeline-panel"><div className="agent-panel-heading"><div><h2>执行时间线</h2><span>{investigationEvents.length} 个事件{investigationReadOnly ? '，历史只读' : ''}</span></div>{investigationRunning && <button type="button" className="text-action" onClick={() => investigationAction('resume')}>继续</button>}</div><div className="investigation-timeline">{investigationEvents.length === 0 ? <div className="agent-empty-state">等待调查事件。</div> : investigationEvents.map((event, index) => <div className="timeline-row" key={`${event.sequence || index}-${event.type}`}><span className={`timeline-dot timeline-${String(event.type).replaceAll('_', '-').toLowerCase()}`} /><div><strong>{event.toolId || event.type}</strong><span>{event.summary || event.reason || statusLabel(event.status)}</span></div></div>)}</div>{failedActions.length > 0 && <div className="action-result-list" aria-label="失败动作">{failedActions.map((item) => <div className="action-result-row" key={item.actionId}><div><strong>{item.toolId || item.actionId}</strong><span>{item.actionId} · {item.error || '动作失败'}{item.evidenceId ? ` · 证据 ${item.evidenceId}` : ''}</span></div>{!investigationReadOnly && <button type="button" className="text-action" onClick={() => investigationAction('retry', item.actionId)}>重试此动作</button>}</div>)}</div>}</div>
        <div className="agent-panel evidence-panel"><div className="agent-panel-heading"><div><h2>证据</h2><span>请求摘要和报告引用已脱敏</span></div></div><div className="evidence-list">{evidence.length === 0 ? <div className="agent-empty-state">工具完成后会显示证据引用。</div> : evidence.map((item) => <div className="evidence-row" key={item.evidenceId}><code>{item.evidenceId}</code><span>{item.summary}</span><b>{item.status}</b></div>)}</div></div>
      </section>}

      <section className="legacy-run-section" aria-label="测试套件运行">
        <div className="legacy-run-heading"><div><h2>测试套件运行</h2><span>保留第一阶段 Profile、报告和实时日志入口</span></div>{run?.runId && <code className="agent-run-id">Run {run.runId}</code>}</div>
        <div className="test-agent-controls"><label>测试 Profile<select value={profile} onChange={(event) => setProfile(event.target.value)} disabled={running}>{PROFILE_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}</select></label><div className="test-agent-actions"><button type="button" className="agent-primary-button" onClick={start} disabled={running}><PlayCircleOutlined aria-hidden="true" /> 开始测试</button><button type="button" className="agent-secondary-button" onClick={cancel} disabled={!running}><StopOutlined aria-hidden="true" /> 停止</button></div></div>
        <div className="test-agent-grid"><div className="agent-panel agent-suite-panel"><div className="agent-panel-heading"><div><h2>测试进度</h2><span>{suites.length ? `${suites.length} 个套件` : '等待测试开始'}</span></div>{run?.environment && <span className={`environment-badge environment-${run.environment.status.toLowerCase()}`}>{run.environment.status}</span>}</div><div className="suite-list">{suites.length === 0 && <div className="agent-empty-state">选择一个 Profile 后开始，结果会在这里逐步出现。</div>}{suites.map((suite) => <div className={`suite-row suite-row-${String(suite.status || 'QUEUED').toLowerCase()}`} key={suite.suiteId}><div className="suite-marker">{statusIcon(suite.status)}</div><div className="suite-copy"><strong>{suite.label || suite.suiteId}</strong><span>{suite.suiteId}</span></div><span className="suite-status">{statusLabel(suite.status)}</span></div>)}</div></div><div className="agent-panel agent-summary-panel"><div className="agent-panel-heading"><div><h2>运行摘要</h2><span>结构化事件流</span></div></div><dl className="agent-summary-list"><div><dt>状态</dt><dd>{statusLabel(run?.status)}</dd></div><div><dt>通过</dt><dd>{run?.counts?.passed ?? '--'}</dd></div><div><dt>失败</dt><dd className={run?.counts?.failed ? 'value-danger' : ''}>{run?.counts?.failed ?? '--'}</dd></div><div><dt>阻断</dt><dd>{run?.counts?.blocked ?? '--'}</dd></div><div><dt>事件</dt><dd>{events.length}</dd></div></dl>{run?.reportRoot && <p className="agent-report-note">报告已生成，完整证据保存在本地 test-results 目录。</p>}</div></div>
        <section className="agent-panel agent-log-panel"><div className="agent-panel-heading"><div><h2>实时日志</h2><span>敏感信息已脱敏</span></div><span className="log-count">{logs.length} 条</span></div><div className="agent-log-stream" aria-live="polite">{logs.length === 0 && <div className="agent-empty-state">尚未收到测试输出。</div>}{logs.map((log, index) => <div className={`agent-log-line agent-log-${log.stream}`} key={`${log.timestamp}-${index}`}><time>{log.timestamp ? new Date(log.timestamp).toLocaleTimeString() : '--:--:--'}</time><code>{log.text}</code></div>)}</div></section>
      </section>
    </main>
  );
}
