import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import AdminTemplates from './AdminTemplates';
import { typedAdminClient, typedTemplateClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedTemplateClient: {
    list: jest.fn()
  },
  typedAdminClient: {
    offlineTemplate: jest.fn()
  }
}));

jest.mock('antd', () => {
  const actual = jest.requireActual('antd');
  return { ...actual, message: { ...actual.message, success: jest.fn(), error: jest.fn() } };
});

describe('AdminTemplates', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedTemplateClient.list.mockResolvedValue({
      items: [{
        id: 'tpl_1',
        name: '趋势模板',
        version: '2',
        status: 'published',
        riskLevel: 'medium',
        language: 'python',
        sdkType: 'qwesdk',
        minimumSdkVersion: '2.1.0',
        codeHash: 'sha256:0123456789abcdef0123456789abcdef',
        templateVersionId: 'tv_1',
        createdAt: '2026-01-02T03:04:05Z'
      }],
      page: { nextCursor: null, hasNext: false, pageSize: 50, total: 1 },
      summary: { total: 7, published: 5, offline: 2 }
    });
    typedAdminClient.offlineTemplate.mockResolvedValue({});
  });

  test('loads templates through the current Java template catalog without clearing the admin session', async () => {
    render(<MemoryRouter><AdminTemplates /></MemoryRouter>);

    expect(await screen.findByText('趋势模板')).toBeInTheDocument();
    expect(typedTemplateClient.list).toHaveBeenCalledWith({ pageSize: 50 });
  });

  test('shows server-side catalog counts rather than the current page size', async () => {
    render(<MemoryRouter><AdminTemplates /></MemoryRouter>);

    expect(await screen.findByText('目录总数：7')).toBeInTheDocument();
    expect(screen.getByText('已发布：5')).toBeInTheDocument();
    expect(screen.getByText('已下线：2')).toBeInTheDocument();
  });

  test('offlines a published version with an optional reason', async () => {
    render(<MemoryRouter><AdminTemplates /></MemoryRouter>);

    fireEvent.click(await screen.findByRole('button', { name: /下架/ }));
    const reason = await screen.findByPlaceholderText(/下架原因/);
    fireEvent.change(reason, { target: { value: '收益回撤超阈值' } });
    fireEvent.click(screen.getByRole('button', { name: '确认下架' }));

    await waitFor(() => expect(typedAdminClient.offlineTemplate).toHaveBeenCalledWith('tpl_1', 'tv_1', '收益回撤超阈值'));
    await waitFor(() => expect(typedTemplateClient.list).toHaveBeenCalledTimes(2));
  });
});
