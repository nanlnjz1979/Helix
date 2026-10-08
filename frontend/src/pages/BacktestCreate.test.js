import React from 'react';
import dayjs from 'dayjs';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import BacktestCreate, { buildBacktestRequest, normalizeDateRangeForDataset } from './BacktestCreate';
import { typedBacktestClient, typedDatasetClient, typedStrategyClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedStrategyClient: {
    list: jest.fn().mockResolvedValue({ items: [] }),
    listVersions: jest.fn().mockResolvedValue({ items: [] }),
    get: jest.fn().mockResolvedValue({ parameters: {} })
  },
  typedDatasetClient: {
    listReady: jest.fn().mockResolvedValue({ items: [] })
  },
  typedBacktestClient: {
    quoteRun: jest.fn(),
    createRun: jest.fn()
  }
}));

beforeEach(() => {
  typedStrategyClient.list.mockReset().mockResolvedValue({ items: [] });
  typedStrategyClient.listVersions.mockReset().mockResolvedValue({ items: [] });
  typedStrategyClient.get.mockReset().mockResolvedValue({ parameters: {} });
  typedDatasetClient.listReady.mockReset().mockResolvedValue({ items: [] });
  typedBacktestClient.quoteRun.mockReset();
  typedBacktestClient.createRun.mockReset();
});

async function renderReadyBacktest() {
  typedStrategyClient.list.mockImplementation(() => {
    return Promise.resolve({ items: [{ id: 'st_ready', name: '均线策略' }] });
  });
  typedStrategyClient.listVersions.mockImplementation(() => {
    return Promise.resolve({ items: [{ id: 'sv_ready', versionNo: 1, codeHash: 'sha256:ready', status: 'published' }] });
  });
  typedDatasetClient.listReady.mockImplementation(() => Promise.resolve({ items: [{
    id: 'cn-stock-daily',
    version: '2026-08-11',
    manifestHash: 'sha256:data',
    adjustmentMode: '前复权',
    coverageStart: '2020-01-01',
    coverageEnd: '2026-08-11'
  }] }));

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled(), { timeout: 10000 });
  const selects = screen.getAllByRole('combobox');
  fireEvent.mouseDown(selects[0]);
  fireEvent.click(await screen.findByText('均线策略', { selector: '.ant-select-item-option-content' }));
  fireEvent.mouseDown(screen.getAllByRole('combobox')[2]);
  fireEvent.click(screen.getByText('cn-stock-daily · 前复权', { selector: '.ant-select-item-option-content' }));
  await waitFor(() => expect(screen.getByRole('button', { name: /获取积分报价/ })).toBeEnabled(), { timeout: 10000 });
}

test('labels a dataset by its display name and Chinese adjustment', async () => {
  typedDatasetClient.listReady.mockResolvedValue({ items: [{
    id: 'V',
    version: '4',
    displayName: 'A股日线',
    manifestHash: 'sha256:data',
    adjustmentMode: 'none',
    coverageStart: '2025-07-01',
    coverageEnd: '2026-09-30'
  }] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[2]).toBeEnabled());
  fireEvent.mouseDown(screen.getAllByRole('combobox')[2]);

  expect(await screen.findByText('A股日线 · 不复权', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
  expect(screen.queryByText('V · none')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('标的')).not.toBeInTheDocument();
});

test('builds an automatic-universe request without client symbols or points', () => {
  const request = buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: { window: 20 },
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH'
  }, { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '前复权' });

  expect(request).toEqual(expect.objectContaining({ strategyVersionId: 'sv_1' }));
  expect(request).not.toHaveProperty('symbols');
  expect(request).not.toHaveProperty('quotedPoints');
  expect(request).not.toHaveProperty('heldPoints');
});

test('quotes a backtest without a client-selected symbol list', async () => {
  await renderReadyBacktest();
  typedBacktestClient.quoteRun.mockResolvedValueOnce({
    quotedPoints: 10,
    pointsBalance: { availablePoints: 50, heldPoints: 0 },
    pricingPolicyVersion: 'pricing-v1'
  });

  fireEvent.click(screen.getByRole('button', { name: /获取积分报价/ }));

  await waitFor(() => expect(typedBacktestClient.quoteRun).toHaveBeenCalledTimes(1));
  expect(typedBacktestClient.quoteRun.mock.calls[0][0]).not.toHaveProperty('symbols');
});

test('uses the saved QWeSDK entry point when selecting a generated factor strategy', async () => {
  typedStrategyClient.list.mockResolvedValue({ items: [{ id: 'st_factor', name: '因子组合策略' }] });
  typedStrategyClient.listVersions.mockResolvedValue({ items: [{ id: 'sv_factor', versionNo: 1, codeHash: 'sha256:factor', status: 'draft' }] });
  typedStrategyClient.get.mockResolvedValue({ parameters: { strategyEntryPoint: 'qwesdk_script_v1' } });
  typedDatasetClient.listReady.mockResolvedValue({ items: [] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled());
  const strategySelect = (await screen.findAllByRole('combobox'))[0];
  fireEvent.mouseDown(strategySelect);
  fireEvent.click(await screen.findByText('因子组合策略', { selector: '.ant-select-item-option-content' }));

  await waitFor(() => expect(typedStrategyClient.get).toHaveBeenCalledWith('st_factor'));
  await waitFor(() => expect(
    screen.getByText('自定义运行脚本', { selector: '.ant-select-selection-item' })
  ).toBeInTheDocument());
  expect(screen.getByText(/main\(runtime\).*自行组织执行流程/)).toBeInTheDocument();
});

test('explains the strategy execution modes in plain language', async () => {
  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled());

  expect(screen.getByText('按回测流程运行（推荐）', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
  expect(screen.getByText(/initialize.*按交易日.*handle_data.*处理行情/)).toBeInTheDocument();

  fireEvent.mouseDown(screen.getAllByRole('combobox').at(-1));
  expect(await screen.findByText('按回测流程运行（推荐）', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
  expect(screen.getByText('自定义运行脚本', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
});

test('clamps a backtest date range to the selected dataset coverage', () => {
  const normalized = normalizeDateRangeForDataset(
    [dayjs('2025-08-08'), dayjs('2026-08-24')],
    { coverageStart: '2026-08-01', coverageEnd: '2026-08-31' }
  );

  expect(normalized.map((value) => value.format('YYYY-MM-DD'))).toEqual([
    '2026-08-01',
    '2026-08-24'
  ]);
});

test('keeps backtest actions enabled when the dataset catalog is empty', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_ready', name: '均线策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [{ id: 'sv_ready', versionNo: 1, codeHash: 'sha256:ready', status: 'published' }] });

  render(
    <MemoryRouter>
      <BacktestCreate />
    </MemoryRouter>
  );

  expect(await screen.findByText('暂无可用数据集版本')).toBeInTheDocument();
  expect(screen.getByText(/策略版本可以直接回测；当前缺少 ready 数据集/)).toBeInTheDocument();
  expect(screen.getAllByRole('combobox')[0]).toBeEnabled();
  expect(screen.getByRole('button', { name: /获取积分报价/ })).toBeEnabled();
  expect(screen.getByRole('button', { name: /提交回测/ })).toBeEnabled();
});

test('preselects the strategy passed from my strategies', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_1', name: '均线策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [{ id: 'sv_1', versionNo: 2, codeHash: 'sha256:abc', status: 'published' }] });
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [{ id: 'cn-stock-daily', version: '2026-08-11', manifestHash: 'sha256:data', adjustmentMode: '前复权', coverageStart: '2020-01-01', coverageEnd: '2026-08-11' }] });

  render(
    <MemoryRouter initialEntries={[{ pathname: '/backtest', state: { strategyId: 'st_1' } }]}>
      <BacktestCreate />
    </MemoryRouter>
  );

  expect(await screen.findByText('均线策略')).toBeInTheDocument();
  expect(screen.getByText('v2 · 已发布')).toBeInTheDocument();
});

test('disables backtest actions when the selected strategy has no runnable version', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [
    { id: 'st_empty', name: '无版本策略' },
    { id: 'st_ready', name: '可运行策略' }
  ] });
  typedStrategyClient.listVersions.mockImplementation((strategyId) => Promise.resolve(
    strategyId === 'st_ready'
      ? { items: [{ id: 'sv_ready', versionNo: 1, codeHash: 'sha256:ready', status: 'published' }] }
      : { items: [] }
  ));
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [{
    id: 'cn-stock-daily', version: '2026-08-11', manifestHash: 'sha256:data', adjustmentMode: '前复权',
    coverageStart: '2020-01-01', coverageEnd: '2026-08-11'
  }] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  await waitFor(() => expect(typedStrategyClient.listVersions).toHaveBeenCalledTimes(2));
  const selects = screen.getAllByRole('combobox');
  fireEvent.mouseDown(selects[0]);
  fireEvent.click(await screen.findByText('无版本策略', { selector: '.ant-select-item-option-content' }));

  expect(screen.getByRole('button', { name: /获取积分报价/ })).toBeDisabled();
  expect(screen.getByRole('button', { name: /提交回测/ })).toBeDisabled();
  expect(screen.getAllByRole('combobox')[1]).toBeDisabled();
});

test('shows a strategy owner draft as runnable and labels its status', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_draft', name: '我的草稿策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [
    { id: 'sv_draft', versionNo: 3, codeHash: 'sha256:draft', status: 'draft' },
    { id: 'sv_published', versionNo: 2, codeHash: 'sha256:published', status: 'published' },
    { id: 'sv_archived', versionNo: 1, codeHash: 'sha256:archived', status: 'archived' }
  ] });
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [{
    id: 'cn-stock-daily',
    version: '2026-08-11',
    manifestHash: 'sha256:data',
    adjustmentMode: '前复权',
    coverageStart: '2020-01-01',
    coverageEnd: '2026-08-11'
  }] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  await waitFor(() => expect(screen.getByRole('button', { name: /获取积分报价/ })).toBeEnabled());
  const selects = await screen.findAllByRole('combobox');
  fireEvent.mouseDown(selects[0]);
  fireEvent.click(await screen.findByText('我的草稿策略', { selector: '.ant-select-item-option-content' }));
  fireEvent.mouseDown(screen.getAllByRole('combobox')[1]);
  expect(screen.getByText('v3 · 草稿')).toBeInTheDocument();
  expect(screen.getByText('v2 · 已发布')).toBeInTheDocument();
  expect(screen.queryByText(/sha256:archived/)).not.toBeInTheDocument();
  expect(screen.queryByText('策略必须先由管理员发布版本，草稿不能直接发起回测。')).not.toBeInTheDocument();
});

test('preselects the strategy passed through the legacy backtest route', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_2', name: '事件策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [{ id: 'sv_2', versionNo: 1, codeHash: 'sha256:def', status: 'published' }] });
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [] });

  render(
    <MemoryRouter initialEntries={['/strategy/backtest/st_2']}>
      <Routes>
        <Route path="/strategy/backtest/:strategyId" element={<BacktestCreate />} />
      </Routes>
    </MemoryRouter>
  );

  expect(await screen.findByText('事件策略')).toBeInTheDocument();
});

test('shows a distinct dataset authorization state when dataset access is denied', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_3', name: '授权策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [] });
  const error = new Error('当前用户无权访问数据集');
  error.response = { data: { code: 'DATASET_ACCESS_DENIED', message: error.message } };
  typedDatasetClient.listReady.mockRejectedValueOnce(error);

  render(
    <MemoryRouter>
      <BacktestCreate />
    </MemoryRouter>
  );

  expect(await screen.findByText('数据集权限不足')).toBeInTheDocument();
  expect(screen.getByText('当前用户无权访问数据集')).toBeInTheDocument();
  expect(screen.queryByText('回测目录加载失败')).not.toBeInTheDocument();
});

test('retries a forbidden strategy catalog request and keeps the error truthful', async () => {
  typedStrategyClient.list
    .mockRejectedValueOnce(Object.assign(new Error('策略权限不足'), {
      response: { status: 403, data: { code: 'PERMISSION_DENIED', message: '当前账号没有策略读取权限' } }
    }))
    .mockResolvedValueOnce({ items: [] });
  typedDatasetClient.listReady.mockResolvedValue({ items: [] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  expect(await screen.findByText('回测目录加载失败')).toBeInTheDocument();
  expect(screen.getByText('当前账号没有策略读取权限')).toBeInTheDocument();
  expect(screen.queryByText('暂无可运行的策略版本')).not.toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重试目录/ }));

  expect(typedStrategyClient.list).toHaveBeenCalledTimes(2);
  expect(await screen.findByText('暂无可运行的策略版本')).toBeInTheDocument();
  await waitFor(() => expect(screen.queryByText('当前账号没有策略读取权限')).not.toBeInTheDocument());
});

test('retries a dataset authorization failure without changing it into an empty success', async () => {
  typedStrategyClient.list.mockResolvedValue({ items: [] });
  typedDatasetClient.listReady
    .mockRejectedValueOnce(Object.assign(new Error('当前用户无权访问数据集'), {
      response: { status: 403, data: { code: 'DATASET_ACCESS_DENIED', message: '当前用户无权访问数据集' } }
    }))
    .mockResolvedValueOnce({ items: [] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  expect(await screen.findByText('数据集权限不足')).toBeInTheDocument();
  expect(screen.getByText('当前用户无权访问数据集')).toBeInTheDocument();
  expect(screen.queryByText('暂无可用数据集版本')).not.toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重试目录/ }));

  expect(typedDatasetClient.listReady).toHaveBeenCalledTimes(2);
  expect(await screen.findByText('暂无可用数据集版本')).toBeInTheDocument();
  expect(screen.queryByText('当前用户无权访问数据集')).not.toBeInTheDocument();
});

test('keeps structured quote errors visible and preserves form input', async () => {
  await renderReadyBacktest();
  typedBacktestClient.quoteRun.mockRejectedValueOnce(Object.assign(new Error('quote request failed (403)'), {
    response: { status: 403, data: { code: 'BACKTEST_CREATE_FORBIDDEN', message: '当前账号没有回测创建权限' } }
  }));

  fireEvent.click(screen.getByRole('button', { name: /获取积分报价/ }));
  await waitFor(() => expect(typedBacktestClient.quoteRun).toHaveBeenCalledTimes(1));

  expect(screen.getByText('积分报价失败')).toBeInTheDocument();
  expect(screen.getByText('当前账号没有回测创建权限')).toBeInTheDocument();
  expect(screen.getByText('BACKTEST_CREATE_FORBIDDEN')).toBeInTheDocument();
  expect(screen.getByDisplayValue('000300.SH')).toBeInTheDocument();
  expect(typedBacktestClient.createRun).not.toHaveBeenCalled();
});

test('keeps points-insufficient quote failures in the dedicated points state', async () => {
  await renderReadyBacktest();
  typedBacktestClient.quoteRun.mockRejectedValueOnce(Object.assign(new Error('积分余额不足'), {
    response: { status: 422, data: { code: 'POINTS_INSUFFICIENT', message: '当前积分余额不足以创建该回测' } }
  }));

  fireEvent.click(screen.getByRole('button', { name: /获取积分报价/ }));
  await waitFor(() => expect(typedBacktestClient.quoteRun).toHaveBeenCalledTimes(1));

  expect(screen.getByText('积分不足')).toBeInTheDocument();
  expect(screen.getByText('当前积分余额不足以创建该回测')).toBeInTheDocument();
  expect(screen.queryByText('积分报价失败')).not.toBeInTheDocument();
});

test('keeps structured create errors visible after the quote succeeds', async () => {
  await renderReadyBacktest();
  typedBacktestClient.quoteRun.mockResolvedValueOnce({
    quotedPoints: 10,
    pointsBalance: { availablePoints: 50, heldPoints: 0 },
    pricingPolicyVersion: 'pricing-v1'
  });
  typedBacktestClient.createRun.mockRejectedValueOnce(Object.assign(new Error('create request failed (500)'), {
    response: { status: 500, data: { code: 'BACKTEST_CREATE_UNAVAILABLE', message: '回测服务暂时不可用，请稍后重试' } }
  }));

  fireEvent.click(screen.getByRole('button', { name: /提交回测/ }));
  await waitFor(() => expect(typedBacktestClient.createRun).toHaveBeenCalledTimes(1));

  expect(screen.getByText('回测提交失败')).toBeInTheDocument();
  expect(screen.getByText('回测服务暂时不可用，请稍后重试')).toBeInTheDocument();
  expect(screen.getByText('BACKTEST_CREATE_UNAVAILABLE')).toBeInTheDocument();
  expect(screen.getByText('服务端积分报价')).toBeInTheDocument();
  expect(screen.queryByText('回测任务已创建')).not.toBeInTheDocument();
  expect(typedBacktestClient.createRun).toHaveBeenCalledTimes(1);
});
