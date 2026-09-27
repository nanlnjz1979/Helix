import React from 'react';
import dayjs from 'dayjs';
import '@testing-library/jest-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import AdminDatasets from './AdminDatasets';
import { typedAdminClient } from '../services/typedHelixApi';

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
    blockDataset: jest.fn(), withdrawDataset: jest.fn()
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

test('defines a ClickHouse dataset with table names and coverage dates only', async () => {
  typedAdminClient.registerDataset.mockResolvedValue({ id: 'table-only', version: 'v4' });
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily / 2026-08-11');
  fireEvent.click(screen.getByRole('button', { name: '登记版本' }));
  expect(screen.getByRole('dialog', { name: '登记数据集版本' })).toHaveClass('admin-datasets-register-modal');
  expect(screen.queryByLabelText('Manifest Hash')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('数据集类型')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('ClickHouse 数据库')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('字段白名单')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('Manifest JSON')).not.toBeInTheDocument();
  expect(document.querySelector('input[type="file"]')).not.toBeInTheDocument();

  fireEvent.change(screen.getByLabelText('数据集 ID'), { target: { value: 'table-only' } });
  fireEvent.change(screen.getByLabelText('版本'), { target: { value: 'v4' } });
  fireEvent.change(screen.getByLabelText('不复权表名'), { target: { value: 'stock_daily_vvv' } });
  fireEvent.change(screen.getByLabelText('前复权表名'), { target: { value: 'stock_daily_qfq_vv' } });
  fireEvent.change(screen.getByLabelText('后复权表名'), { target: { value: 'stock_daily_hfq_vv' } });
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
    manifestJson: {
      datasetId: 'table-only', releaseVersion: 'v4', sourceType: 'clickhouse',
      schemaVersion: 'v1', storageMode: 'immutable_table',
      coverage: { start: today, end: today },
      components: { daily: { database: 'default', tables: {
        none: 'stock_daily_vvv', qfq: 'stock_daily_qfq_vv', hfq: 'stock_daily_hfq_vv'
      } } }
    },
    componentCoverage: { daily: { database: 'default', tables: {
      none: 'stock_daily_vvv', qfq: 'stock_daily_qfq_vv', hfq: 'stock_daily_hfq_vv'
    } } }
  })));
  expect(typedAdminClient.registerDataset.mock.calls[0][0].manifestJson).not.toHaveProperty('columns');
});

test('requires a reason before publishing a registered dataset', async () => {
  render(<AdminDatasets />);
  await screen.findByText('cn-stock-daily / 2026-08-11');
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
  await screen.findByText('cn-stock-daily / 2026-08-11');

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

  fireEvent.click(screen.getByRole('button', { name: '登记', exact: true }));
  expect(await screen.findByText('登记失败')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: '登记', exact: true }));
  await waitFor(() => expect(typedAdminClient.registerDataset).toHaveBeenCalledTimes(2));

  fireEvent.click(screen.getByRole('button', { name: '发布' }));
  expect(screen.queryByText('manifest hash 与 Manifest JSON 不一致')).not.toBeInTheDocument();
});
