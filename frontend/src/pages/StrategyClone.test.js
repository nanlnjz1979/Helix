import React from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import StrategyClone from './StrategyClone';
import { typedTemplateClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedTemplateClient: {
    list: jest.fn(),
    get: jest.fn(),
    clone: jest.fn()
  }
}));

const template = {
  id: 'tpl_1',
  name: '均线模板',
  version: '1.0.0',
  status: 'published',
  riskLevel: 'low',
  language: 'python',
  sdkType: 'qwesdk'
};

const LocationProbe = () => {
  const location = useLocation();
  return <output data-testid="location">{location.pathname}</output>;
};

const renderPage = () => render(
  <MemoryRouter initialEntries={['/strategy/clone']}>
    <Routes>
      <Route path="*" element={<><StrategyClone /><LocationProbe /></>} />
    </Routes>
  </MemoryRouter>
);

describe('StrategyClone', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedTemplateClient.list.mockResolvedValue({ items: [template] });
    typedTemplateClient.get.mockResolvedValue(template);
    typedTemplateClient.clone.mockResolvedValue({ id: 'st_1', name: template.name });
  });

  test('loads templates through the typed client and shows selected details', async () => {
    renderPage();

    expect(await screen.findByText('均线模板')).toBeInTheDocument();
    expect(typedTemplateClient.list).toHaveBeenCalledWith({ pageSize: 50 });

    fireEvent.click(screen.getByText('均线模板'));

    expect(await screen.findByText('qwesdk')).toBeInTheDocument();
    expect(typedTemplateClient.get).toHaveBeenCalledWith('tpl_1');
  });

  test('shows an empty state when the typed list has no templates', async () => {
    typedTemplateClient.list.mockResolvedValue({ items: [] });

    renderPage();

    expect(await screen.findByText('暂无可用模板')).toBeInTheDocument();
  });

  test('offers retry after a list failure', async () => {
    typedTemplateClient.list
      .mockRejectedValueOnce(new Error('network down'))
      .mockResolvedValueOnce({ items: [template] });

    renderPage();

    expect(await screen.findByText('模板列表加载失败')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '重试' }));

    expect(await screen.findByText('均线模板')).toBeInTheDocument();
    expect(typedTemplateClient.list).toHaveBeenCalledTimes(2);
  });

  test('clones the selected template and navigates to my strategies', async () => {
    renderPage();
    fireEvent.click(await screen.findByText('均线模板'));
    expect(await screen.findByText('qwesdk')).toBeInTheDocument();
    fireEvent.click(await screen.findByRole('button', { name: '克隆为策略' }));

    await waitFor(() => expect(typedTemplateClient.clone).toHaveBeenCalledWith('tpl_1', expect.any(String)));
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/my-strategies'));
  });

  test('reuses the same idempotency key when retrying a failed clone', async () => {
    // 克隆要结算积分，重试必须复用同一个键，否则网络抖动一次就扣两次。
    typedTemplateClient.clone
      .mockRejectedValueOnce(new Error('网络中断'))
      .mockResolvedValueOnce({ id: 'st_1', name: template.name });

    renderPage();
    fireEvent.click(await screen.findByText('均线模板'));
    expect(await screen.findByText('qwesdk')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '克隆为策略' }));
    expect(await screen.findByText('网络中断')).toBeInTheDocument();
    // 错误提示先渲染、loading 后复位的情况在负载高时会出现；等按钮退出 loading 再点，
    // 否则第二次点击会被 antd 吞掉，测试变成随机失败。
    await waitFor(() => expect(screen.getByRole('button', { name: '克隆为策略' })).not.toHaveClass('ant-btn-loading'));

    fireEvent.click(screen.getByRole('button', { name: '克隆为策略' }));
    await waitFor(() => expect(typedTemplateClient.clone).toHaveBeenCalledTimes(2));

    const firstKey = typedTemplateClient.clone.mock.calls[0][1];
    const secondKey = typedTemplateClient.clone.mock.calls[1][1];
    expect(firstKey).toBeTruthy();
    expect(secondKey).toBe(firstKey);
  });
});
