import React from 'react';
import '@testing-library/jest-dom';
import { fireEvent, render, screen } from '@testing-library/react';
import DataCenter from './DataCenter';
import { typedDatasetClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedDatasetClient: { listReady: jest.fn(), getQuality: jest.fn() }
}));

beforeEach(() => {
  typedDatasetClient.listReady.mockReset();
  typedDatasetClient.getQuality.mockReset();
});

test('shows authorized datasets and opens quality details', async () => {
  typedDatasetClient.listReady.mockResolvedValue({ items: [{
    id: 'cn-stock-daily', version: '2026-08-11', adjustmentMode: '前复权',
    coverageStart: '2020-01-01', coverageEnd: '2026-08-11', qualityStatus: 'ready'
  }] });
  typedDatasetClient.getQuality.mockResolvedValue({
    datasetId: 'cn-stock-daily', version: '2026-08-11', qualityStatus: 'ready',
    manifestHash: 'sha256:data', coverageStart: '2020-01-01', coverageEnd: '2026-08-11',
    adjustmentMode: '前复权', issues: []
  });

  render(<DataCenter />);

  expect(await screen.findByText('cn-stock-daily')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: '查看质量' }));
  expect(await screen.findByText('sha256:data')).toBeInTheDocument();
  expect(typedDatasetClient.getQuality).toHaveBeenCalledWith('cn-stock-daily', '2026-08-11');
});

test('shows retry state when the authorized catalog fails', async () => {
  typedDatasetClient.listReady.mockRejectedValue(new Error('catalog down'));
  render(<DataCenter />);
  expect(await screen.findByText('数据集目录加载失败')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '重试' })).toBeInTheDocument();
});
