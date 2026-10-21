import React from 'react';
import dayjs from 'dayjs';
import '@testing-library/jest-dom';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import AdminDatasets from './AdminDatasets';
import { typedAdminClient } from '../services/typedHelixApi';

// 整页集成测试渲染较重（表格 + 多个筛选控件），默认 5000ms 超时容易被饿死。
jest.setTimeout(20000);

if (!globalThis.crypto?.subtle) {
  Object.defineProperty(globalThis, 'crypto', { value: require('crypto').webcrypto, configurable: true });
}
if (typeof globalThis.TextEncoder === 'undefined') {
  globalThis.TextEncoder = require('util').TextEncoder;
}

jest.mock('antd', () => {
  const actual = jest.requireActual('antd');
  const React = require('react');
  const dayjs = require('dayjs');
  return {
    ...actual,
    DatePicker: ({ value, onChange, ...props }) => React.createElement('input', {
      ...props,
      className: 'ant-picker',
      value: value?.format?.('YYYY-MM-DD') || '',
      onChange: (event) => onChange?.(dayjs(event.target.value), event.target.value)
    })
  };
});

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    listDatasets: jest.fn(), registerDataset: jest.fn(), publishDataset: jest.fn(),
    blockDataset: jest.fn(), withdrawDataset: jest.fn(),
    updateDatasetMetadata: jest.fn(), deleteDataset: jest.fn()
  }
}));

beforeEach(() => {
  Object.values(typedAdminClient).forEach((method) => method.mockReset());
  typedAdminClient.listDatasets.mockResolvedValue({ items: [{
    id: 'cn-stock-daily', version: '2026-08-11', sourceProvider: 'stockdata',
    market: 'CN_A_SHARE', frequency: '1d', coverageStart: '2020-01-01', coverageEnd: '2026-08-11',
    qualityStatus: 'ready', lifecycleStatus: 'registered'
  }], total: 1 });
});

test('defaults daily adjustment tables to the current stockdata views', async () => {
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');
  fireEvent.click(screen.getByRole('button', { name: '登记版本' }));

  expect(screen.getByLabelText('不复权表名')).toHaveValue('stock_daily');
  expect(screen.getByLabelText('前复权表名')).toHaveValue('stock_daily_qfq_v');
  expect(screen.getByLabelText('后复权表名')).toHaveValue('stock_daily_hfq_v');
});

test('defines a ClickHouse dataset with table names and coverage dates only', async () => {
  typedAdminClient.registerDataset.mockResolvedValue({ id: 'table-only', version: 'v4' });
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');
  fireEvent.click(screen.getByRole('button', { name: '登记版本' }));
  // 登记表单内联在表格上方，不再是弹窗。
  expect(screen.getByText('登记数据集版本')).toBeInTheDocument();
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('Manifest Hash')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('数据集类型')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('ClickHouse 数据库')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('字段白名单')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('Manifest JSON')).not.toBeInTheDocument();
  expect(document.querySelector('input[type="file"]')).not.toBeInTheDocument();

  fireEvent.change(screen.getByLabelText('数据集 ID'), { target: { value: 'table-only' } });
  fireEvent.change(screen.getByLabelText('版本'), { target: { value: 'v4' } });
  fireEvent.change(screen.getByLabelText('市场'), { target: { value: 'CN_A_SHARE' } });
  fireEvent.change(screen.getByLabelText('频率'), { target: { value: '1d' } });
  fireEvent.change(screen.getByLabelText('显示名'), { target: { value: 'A股日线' } });
  fireEvent.change(screen.getByLabelText('不复权表名'), { target: { value: 'stock_daily' } });
  fireEvent.change(screen.getByLabelText('前复权表名'), { target: { value: 'stock_daily_qfq_v' } });
  fireEvent.change(screen.getByLabelText('后复权表名'), { target: { value: 'stock_daily_hfq_v' } });
  const dateInputs = screen.getAllByPlaceholderText('请选择日期');
  const today = dayjs().format('YYYY-MM-DD');
  fireEvent.change(dateInputs[0], { target: { value: today } });
  fireEvent.keyDown(dateInputs[0], { key: 'Enter', code: 'Enter' });
  fireEvent.change(dateInputs[1], { target: { value: today } });
  fireEvent.keyDown(dateInputs[1], { key: 'Enter', code: 'Enter' });
  fireEvent.click(screen.getByRole('button', { name: '登记', exact: true }));

  await waitFor(() => expect(typedAdminClient.registerDataset).toHaveBeenCalledWith(expect.objectContaining({
    id: 'table-only', version: 'v4', manifestHash: expect.stringMatching(/^sha256:/),
    storageMode: 'immutable_table', adjustmentMode: 'none',
    coverageStart: today, coverageEnd: today,
    market: 'CN_A_SHARE', frequency: '1d', displayName: 'A股日线',
    manifestJson: {
      datasetId: 'table-only', releaseVersion: 'v4', sourceType: 'clickhouse',
      schemaVersion: 'v1', storageMode: 'immutable_table',
      coverage: { start: today, end: today },
      components: { daily: { database: 'default', tables: {
        none: 'stock_daily', qfq: 'stock_daily_qfq_v', hfq: 'stock_daily_hfq_v'
      } } }
    },
    componentCoverage: { daily: { database: 'default', tables: {
      none: 'stock_daily', qfq: 'stock_daily_qfq_v', hfq: 'stock_daily_hfq_v'
    } } }
  })));
  expect(typedAdminClient.registerDataset.mock.calls[0][0].manifestJson).not.toHaveProperty('columns');
});

test('lets the admin register a 后复权 dataset for the dual-mode strategy', async () => {
  typedAdminClient.registerDataset.mockResolvedValue({ id: 'bb', version: 'v2' });
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');
  fireEvent.click(screen.getByRole('button', { name: '登记版本' }));

  // 复权方式默认「不复权」；必须能改成「后复权」，否则双口径策略永远拿不到复权信号面板。
  fireEvent.mouseDown(screen.getByLabelText('复权方式'));
  fireEvent.click(await screen.findByText('后复权', { selector: '.ant-select-item-option-content' }));

  fireEvent.change(screen.getByLabelText('数据集 ID'), { target: { value: 'bb' } });
  fireEvent.change(screen.getByLabelText('版本'), { target: { value: 'v2' } });
  // 三张表名沿用默认值（stock_daily / stock_daily_qfq_v / stock_daily_hfq_v）。
  const dateInputs = screen.getAllByPlaceholderText('请选择日期');
  const today = dayjs().format('YYYY-MM-DD');
  fireEvent.change(dateInputs[0], { target: { value: today } });
  fireEvent.keyDown(dateInputs[0], { key: 'Enter', code: 'Enter' });
  fireEvent.change(dateInputs[1], { target: { value: today } });
  fireEvent.keyDown(dateInputs[1], { key: 'Enter', code: 'Enter' });
  fireEvent.click(screen.getByRole('button', { name: '登记', exact: true }));

  await waitFor(() => expect(typedAdminClient.registerDataset).toHaveBeenCalledWith(
    expect.objectContaining({ id: 'bb', version: 'v2', adjustmentMode: 'hfq' })
  ));
});

test('requires a reason before publishing a registered dataset', async () => {
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');
  fireEvent.click(screen.getByRole('button', { name: '发布' }));
  expect(screen.getByRole('button', { name: '确定' })).toBeDisabled();
  fireEvent.change(screen.getByPlaceholderText('请输入操作原因'), { target: { value: '质量检查通过' } });
  fireEvent.click(screen.getByRole('button', { name: '确定' }));
  await waitFor(() => expect(typedAdminClient.publishDataset).toHaveBeenCalledWith(
    'cn-stock-daily', '2026-08-11', '质量检查通过'
  ));
});

test('clears a previous registration error before opening a lifecycle action', async () => {
  typedAdminClient.registerDataset
    .mockRejectedValueOnce(new Error('manifest hash 与 Manifest JSON 不一致'))
    .mockResolvedValueOnce({ id: 'new-data', version: 'v1' });
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');

  fireEvent.click(screen.getByRole('button', { name: '登记版本' }));
  fireEvent.change(screen.getByLabelText('数据集 ID'), { target: { value: 'new-data' } });
  fireEvent.change(screen.getByLabelText('版本'), { target: { value: 'v1' } });
  fireEvent.change(screen.getByLabelText('不复权表名'), { target: { value: 'release_v1_stock_daily_none' } });
  fireEvent.change(screen.getByLabelText('前复权表名'), { target: { value: 'release_v1_stock_daily_qfq' } });
  fireEvent.change(screen.getByLabelText('后复权表名'), { target: { value: 'release_v1_stock_daily_hfq' } });
  const dateInputs = screen.getAllByPlaceholderText('请选择日期');
  const today = dayjs().format('YYYY-MM-DD');
  fireEvent.change(dateInputs[0], { target: { value: today } });
  fireEvent.keyDown(dateInputs[0], { key: 'Enter', code: 'Enter' });
  fireEvent.change(dateInputs[1], { target: { value: today } });
  fireEvent.keyDown(dateInputs[1], { key: 'Enter', code: 'Enter' });

  // 直接派发 form 的 submit 事件：jsdom 下点击 submit 按钮触发提交不稳定，会偶发吞掉第二次点击。
  // eslint-disable-next-line testing-library/no-node-access
  const submitRegister = () => fireEvent.submit(screen.getByRole('button', { name: '登记', exact: true }).closest('form'));
  submitRegister();
  expect(await screen.findByText('登记失败')).toBeInTheDocument();
  submitRegister();
  await waitFor(() => expect(typedAdminClient.registerDataset).toHaveBeenCalledTimes(2));

  fireEvent.click(screen.getByRole('button', { name: '发布' }));
  expect(screen.queryByText('manifest hash 与 Manifest JSON 不一致')).not.toBeInTheDocument();
});

test('moves focus into the inline panel and back to the register button', async () => {
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');
  const registerButton = screen.getByRole('button', { name: '登记版本' });
  fireEvent.click(registerButton);
  expect(screen.getByLabelText('数据集 ID')).toHaveFocus();
  fireEvent.click(screen.getByRole('button', { name: '收起' }));
  expect(screen.queryByLabelText('数据集 ID')).not.toBeInTheDocument();
  expect(registerButton).toHaveFocus();
});

test('shows the adjustment mode and filters the list by it', async () => {
  typedAdminClient.listDatasets.mockResolvedValue({ items: [{
    id: 'bb', version: 'v2', adjustmentMode: 'hfq', coverageStart: '2020-01-01', coverageEnd: '2026-08-11',
    qualityStatus: 'ready', lifecycleStatus: 'ready'
  }], total: 1, page: 1, pageSize: 50 });
  render(<AdminDatasets />);
  await screen.findByText('bb');

  // 列表必须能看出哪个版本是后复权，否则登记了口径也白选。
  expect(screen.getByText('后复权')).toBeInTheDocument();

  fireEvent.mouseDown(screen.getByRole('combobox', { name: '复权方式筛选' }));
  fireEvent.click(await screen.findByText('前复权', { selector: '.ant-select-item-option-content' }));

  await waitFor(() => expect(typedAdminClient.listDatasets).toHaveBeenLastCalledWith(
    expect.objectContaining({ adjustmentMode: 'qfq', page: 1 })
  ));
});

test('deletes a dataset version once a reason is given', async () => {
  typedAdminClient.deleteDataset.mockResolvedValue(undefined);
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');

  fireEvent.click(screen.getByRole('button', { name: '删除' }));
  // 删除不可恢复，必须先填原因才能提交。
  expect(screen.getByRole('button', { name: '确定' })).toBeDisabled();
  fireEvent.change(screen.getByPlaceholderText('请输入操作原因'), { target: { value: '登记错误' } });
  fireEvent.click(screen.getByRole('button', { name: '确定' }));

  await waitFor(() => expect(typedAdminClient.deleteDataset).toHaveBeenCalledWith(
    'cn-stock-daily', '2026-08-11', '登记错误'
  ));
});

test('edits display name, market and frequency without touching identity fields', async () => {
  typedAdminClient.updateDatasetMetadata.mockResolvedValue({ id: 'cn-stock-daily', version: '2026-08-11' });
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');

  fireEvent.click(screen.getByRole('button', { name: '编辑' }));
  // 市场/频率按当前值预填，只改显示名。
  expect(await screen.findByLabelText('市场')).toHaveValue('CN_A_SHARE');
  fireEvent.change(screen.getByLabelText('显示名'), { target: { value: 'A股日线' } });
  fireEvent.click(screen.getByRole('button', { name: '保存' }));

  await waitFor(() => expect(typedAdminClient.updateDatasetMetadata).toHaveBeenCalledWith(
    'cn-stock-daily', '2026-08-11', { displayName: 'A股日线', market: 'CN_A_SHARE', frequency: '1d' }
  ));
});

test('localizes quality status and shows single-day coverage', async () => {
  typedAdminClient.listDatasets.mockResolvedValue({ items: [{
    id: 'ds-warn', version: 'v1', sourceProvider: 'stockdata',
    coverageStart: '2026-01-01', coverageEnd: '2026-01-01',
    qualityStatus: 'warning', lifecycleStatus: 'ready'
  }], total: 1 });
  render(<AdminDatasets />);
  expect(await screen.findByText('告警')).toBeInTheDocument();
  expect(screen.getByText('单日 2026-01-01')).toBeInTheDocument();
  expect(screen.queryByText('warning')).not.toBeInTheDocument();
});

test('requests the dataset list with pagination parameters', async () => {
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');
  expect(typedAdminClient.listDatasets).toHaveBeenCalledWith(expect.objectContaining({ page: 1, pageSize: 50 }));
});

test('sends the keyword filter to the server and resets to the first page', async () => {
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');

  const search = screen.getByPlaceholderText('搜索数据集 ID');
  fireEvent.change(search, { target: { value: 'codex' } });
  fireEvent.keyDown(search, { key: 'Enter', code: 'Enter' });

  await waitFor(() => expect(typedAdminClient.listDatasets).toHaveBeenLastCalledWith(
    expect.objectContaining({ q: 'codex', page: 1 })
  ));
});

test('shows a loading skeleton before the list resolves', async () => {
  let resolveList;
  typedAdminClient.listDatasets.mockReturnValue(new Promise((resolve) => { resolveList = resolve; }));
  render(<AdminDatasets />);
  expect(screen.getByLabelText('加载中')).toBeInTheDocument();
  resolveList({ items: [], total: 0, page: 1, pageSize: 50 });
  expect(await screen.findByText('暂无登记的数据集版本')).toBeInTheDocument();
});

test('shows the empty state when no versions match', async () => {
  typedAdminClient.listDatasets.mockResolvedValue({ items: [], total: 0, page: 1, pageSize: 50 });
  render(<AdminDatasets />);
  expect(await screen.findByText('暂无登记的数据集版本')).toBeInTheDocument();
});

test('shows a retry alert when the list request fails, then recovers', async () => {
  typedAdminClient.listDatasets.mockRejectedValueOnce(new Error('offline'));
  render(<AdminDatasets />);
  expect(await screen.findByText('数据集管理加载失败')).toBeInTheDocument();

  typedAdminClient.listDatasets.mockResolvedValue({ items: [{
    id: 'cn-stock-daily', version: '2026-08-11', sourceProvider: 'stockdata',
    coverageStart: '2020-01-01', coverageEnd: '2026-08-11',
    qualityStatus: 'ready', lifecycleStatus: 'ready'
  }], total: 1, page: 1, pageSize: 50 });
  fireEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('cn-stock-daily')).toBeInTheDocument();
});

test('requests the next page when the pager changes', async () => {
  typedAdminClient.listDatasets.mockResolvedValue({ items: [{
    id: 'cn-stock-daily', version: '2026-08-11', sourceProvider: 'stockdata',
    coverageStart: '2020-01-01', coverageEnd: '2026-08-11',
    qualityStatus: 'ready', lifecycleStatus: 'ready'
  }], total: 120, page: 1, pageSize: 50 });
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');

  fireEvent.click(screen.getByTitle('2'));
  await waitFor(() => expect(typedAdminClient.listDatasets).toHaveBeenLastCalledWith(
    expect.objectContaining({ page: 2 })
  ));
});

test('shows the empty state when a keyword filter matches nothing', async () => {
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');

  typedAdminClient.listDatasets.mockResolvedValue({ items: [], total: 0, page: 1, pageSize: 50 });
  const search = screen.getByPlaceholderText('搜索数据集 ID');
  fireEvent.change(search, { target: { value: 'zzz' } });
  fireEvent.keyDown(search, { key: 'Enter', code: 'Enter' });

  expect(await screen.findByText('暂无登记的数据集版本')).toBeInTheDocument();
});

test('the runnable-only view filters by ready lifecycle and quality', async () => {
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');

  fireEvent.click(screen.getByRole('button', { name: '仅可回测版本' }));
  await waitFor(() => expect(typedAdminClient.listDatasets).toHaveBeenLastCalledWith(
    expect.objectContaining({ lifecycleStatus: 'ready', qualityStatus: 'ready', page: 1 })
  ));
});

test('the aggregate view groups by dataset', async () => {
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');

  fireEvent.click(screen.getByRole('button', { name: '按数据集聚合' }));
  await waitFor(() => expect(typedAdminClient.listDatasets).toHaveBeenLastCalledWith(
    expect.objectContaining({ groupBy: 'dataset', page: 1 })
  ));
});

test('shows the version count and drills into that dataset', async () => {
  typedAdminClient.listDatasets.mockResolvedValue({ items: [{
    id: 'V', version: 'v4', versionCount: 3, sourceProvider: 'stockdata',
    coverageStart: '2025-07-01', coverageEnd: '2026-09-30',
    qualityStatus: 'ready', lifecycleStatus: 'ready'
  }], total: 1, page: 1, pageSize: 50 });
  render(<AdminDatasets />);

  const drill = await screen.findByRole('button', { name: /共 3 个版本/ });
  fireEvent.click(drill);

  // 下钻：按精确 datasetId 过滤、退出聚合、回到第 1 页
  await waitFor(() => expect(typedAdminClient.listDatasets).toHaveBeenLastCalledWith(
    expect.objectContaining({ datasetId: 'V', groupBy: undefined, page: 1 })
  ));
});

test('ignores a list response that arrives after a newer search', async () => {
  const row = (id) => ({
    id, version: '2026-08-11', sourceProvider: 'stockdata', market: 'CN_A_SHARE', frequency: '1d',
    coverageStart: '2020-01-01', coverageEnd: '2026-08-11', qualityStatus: 'ready', lifecycleStatus: 'registered'
  });
  let resolveStale;
  const staleResponse = new Promise((resolve) => { resolveStale = resolve; });
  typedAdminClient.listDatasets.mockImplementation((params) => {
    if (params?.q === 'stale') return staleResponse;            // 第一次搜索：慢
    if (params?.q === 'newer') return Promise.resolve({ items: [row('newer-dataset')], total: 1 });
    return Promise.resolve({ items: [row('cn-stock-daily')], total: 1 });
  });

  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily');

  const search = screen.getByPlaceholderText('搜索数据集 ID');
  await userEvent.clear(search);
  await userEvent.type(search, 'stale{enter}');

  await userEvent.clear(search);
  await userEvent.type(search, 'newer{enter}');
  expect(await screen.findByText('newer-dataset')).toBeInTheDocument();

  // 第一次搜索的响应现在才回来：序号更旧，必须丢弃，不能把表格改回旧结果。
  await act(async () => {
    resolveStale({ items: [row('stale-dataset')], total: 1 });
  });
  expect(screen.queryByText('stale-dataset')).not.toBeInTheDocument();
  expect(screen.getByText('newer-dataset')).toBeInTheDocument();
});
