import React from 'react';
import '@testing-library/jest-dom';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import TestAgent, { resolveTestAgentBaseUrl } from './TestAgent';

class MockEventSource {
  static instances = [];

  constructor(url) {
    this.url = url;
    this.onmessage = null;
    this.onerror = null;
    this.closed = false;
    MockEventSource.instances.push(this);
  }

  close() {
    this.closed = true;
  }

  send(event) {
    this.onmessage?.({ data: JSON.stringify(event) });
  }
}

beforeEach(() => {
  MockEventSource.instances = [];
  global.EventSource = MockEventSource;
  global.fetch = jest.fn().mockResolvedValue({
    ok: true,
    status: 202,
    json: async () => ({ runId: 'run_1', status: 'QUEUED' })
  });
});

afterEach(() => {
  delete global.EventSource;
  delete global.fetch;
});

test('resolves the test-agent endpoint from browser-safe runtime inputs', () => {
  expect(resolveTestAgentBaseUrl()).toBe('/api/test-agent');
  expect(resolveTestAgentBaseUrl({
    injectedEnv: { VITE_TEST_AGENT_BASE_URL: 'http://127.0.0.1:3010/api/test-agent/' }
  })).toBe('http://127.0.0.1:3010/api/test-agent');
});

test('starts a run and renders incremental suite output from SSE', async () => {
  render(<MemoryRouter><TestAgent /></MemoryRouter>);

  expect(screen.getByRole('heading', { name: '测试 Agent' })).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /开始测试/ }));
  await waitFor(() => expect(MockEventSource.instances).toHaveLength(1));

  const source = MockEventSource.instances[0];
  source.send({ type: 'plan-ready', runId: 'run_1', suiteIds: ['contract'] });
  source.send({ type: 'output', runId: 'run_1', text: '[contract] JSON Schema 契约测试' });
  source.send({
    type: 'suite-updated',
    runId: 'run_1',
    suiteId: 'contract',
    label: 'JSON Schema 契约测试',
    status: 'RUNNING',
    suite: { suiteId: 'contract', label: 'JSON Schema 契约测试', status: 'RUNNING' }
  });
  source.send({ type: 'output', runId: 'run_1', text: '  PASSED (12ms)' });
  source.send({
    type: 'suite-updated',
    runId: 'run_1',
    suiteId: 'contract',
    status: 'PASSED',
    suite: { suiteId: 'contract', label: 'JSON Schema 契约测试', status: 'PASSED' }
  });
  source.send({ type: 'run-finished', runId: 'run_1', status: 'PASSED', counts: { passed: 1, failed: 0, blocked: 0 } });

  expect(await screen.findByText('JSON Schema 契约测试')).toBeInTheDocument();
  expect(screen.getAllByText('通过').length).toBeGreaterThan(0);
  expect(screen.getAllByText(/JSON Schema 契约测试/).length).toBeGreaterThanOrEqual(2);
});

test('shows a server error and keeps the console usable', async () => {
  global.fetch.mockResolvedValueOnce({
    ok: false,
    status: 409,
    json: async () => ({ message: '已有测试正在运行' })
  });
  render(<MemoryRouter><TestAgent /></MemoryRouter>);

  await userEvent.click(screen.getByRole('button', { name: /开始测试/ }));

  expect(await screen.findByRole('alert')).toHaveTextContent('已有测试正在运行');
  expect(screen.getByRole('button', { name: /开始测试/ })).toBeEnabled();
});

test('submits a question and renders hypotheses, timeline, evidence, and conclusion', async () => {
  global.fetch.mockImplementation(async (url) => {
    if (String(url).endsWith('/investigations')) {
      return { ok: true, status: 202, json: async () => ({ investigationId: 'investigation_1', status: 'CREATED' }) };
    }
    return { ok: true, status: 200, json: async () => ({}) };
  });
  render(<MemoryRouter><TestAgent /></MemoryRouter>);
  await userEvent.type(screen.getByLabelText('问题描述'), '策略列表加载失败');
  await userEvent.click(screen.getByRole('button', { name: '开始调查' }));
  await waitFor(() => expect(MockEventSource.instances).toHaveLength(1));
  const source = MockEventSource.instances[0];
  source.send({ type: 'plan-created', investigationId: 'investigation_1', summary: '策略诊断计划' });
  source.send({ type: 'hypothesis-created', investigationId: 'investigation_1', hypothesis: { id: 'auth-missing', statement: '当前会话没有有效认证信息', confidence: 0.35, status: 'OPEN' } });
  source.send({ type: 'tool-started', investigationId: 'investigation_1', toolId: 'auth.check', summary: '确认会话' });
  source.send({ type: 'evidence-added', investigationId: 'investigation_1', evidence: { evidenceId: 'evidence-1', summary: '会话有效', status: 'COMPLETED' } });
  source.send({ type: 'conclusion-updated', investigationId: 'investigation_1', conclusion: { rootCause: '当前证据尚未确认明确根因', confidence: 0.2 } });
  expect(await screen.findByText('当前假设')).toBeInTheDocument();
  expect(await screen.findByText('auth.check')).toBeInTheDocument();
  expect(await screen.findByText('根因')).toBeInTheDocument();
});

test('renders a confirmation action without confirming it automatically', async () => {
  global.fetch.mockImplementation(async (url) => {
    if (String(url).endsWith('/investigations')) {
      return { ok: true, status: 202, json: async () => ({ investigationId: 'investigation_2', status: 'CREATED' }) };
    }
    return { ok: true, status: 202, json: async () => ({ status: 'PASSED' }) };
  });
  render(<MemoryRouter><TestAgent /></MemoryRouter>);
  await userEvent.click(screen.getByRole('tab', { name: '向导模式' }));
  await userEvent.click(screen.getByRole('button', { name: '开始调查' }));
  await waitFor(() => expect(MockEventSource.instances).toHaveLength(1));
  MockEventSource.instances[0].send({ type: 'confirmation-required', investigationId: 'investigation_2', toolId: 'business.create-backtest', summary: '创建回测并可能消耗积分', confirmation: { auditId: 'audit-1' } });
  expect(await screen.findByRole('button', { name: '确认执行' })).toBeInTheDocument();
  expect(global.fetch).not.toHaveBeenCalledWith(expect.stringContaining('/confirm'), expect.anything());
});

test('shows a failed action and retries only that action by id', async () => {
  global.fetch.mockImplementation(async (url) => {
    if (String(url).endsWith('/investigations')) {
      return { ok: true, status: 202, json: async () => ({ investigationId: 'investigation_retry', status: 'CREATED' }) };
    }
    return { ok: true, status: 202, json: async () => ({ status: 'RUNNING' }) };
  });
  render(<MemoryRouter><TestAgent /></MemoryRouter>);
  await userEvent.type(screen.getByLabelText('问题描述'), '策略列表加载失败');
  await userEvent.click(screen.getByRole('button', { name: '开始调查' }));
  await waitFor(() => expect(MockEventSource.instances).toHaveLength(1));
  MockEventSource.instances[0].send({ type: 'tool-started', investigationId: 'investigation_retry', actionId: 'strategy-list', toolId: 'api.request', summary: '请求策略列表' });
  MockEventSource.instances[0].send({ type: 'tool-finished', investigationId: 'investigation_retry', actionId: 'strategy-list', toolId: 'api.request', status: 'FAILED', error: 'HTTP 500' });
  const retry = await screen.findByRole('button', { name: '重试此动作' });
  await userEvent.click(retry);
  await waitFor(() => expect(global.fetch).toHaveBeenCalledWith(
    expect.stringContaining('/investigations/investigation_retry/retry'),
    expect.objectContaining({ body: JSON.stringify({ actionId: 'strategy-list' }) })
  ));
});
