import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import ApiStatus from './ApiStatus';

describe('ApiStatus', () => {
  test('shows loading while the health request is pending', () => {
    const client = { getLive: () => new Promise(() => {}) };

    render(<ApiStatus client={client} />);

    expect(screen.getByText('正在检查服务连接')).toBeInTheDocument();
  });

  test('shows connected after the health request succeeds', async () => {
    const client = { getLive: jest.fn().mockResolvedValue({ status: 'UP' }) };

    render(<ApiStatus client={client} />);

    await waitFor(() => expect(screen.getByText('服务连接正常')).toBeInTheDocument());
    expect(client.getLive).toHaveBeenCalledTimes(1);
  });

  test('shows a recoverable unavailable state after the health request fails', async () => {
    const client = { getLive: jest.fn().mockRejectedValue(new Error('connection refused')) };

    render(<ApiStatus client={client} />);

    await waitFor(() => expect(screen.getByText('服务暂不可用')).toBeInTheDocument());
    expect(screen.getByText('请稍后重试，历史页面仍可继续查看')).toBeInTheDocument();
  });

  test('uses the typed health client by default', async () => {
    const originalFetch = global.fetch;
    global.fetch = jest.fn().mockResolvedValue(new Response(JSON.stringify({ status: 'UP' }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' }
    }));

    render(<ApiStatus />);

    await waitFor(() => expect(screen.getByText('服务连接正常')).toBeInTheDocument());
    expect(global.fetch).toHaveBeenCalledTimes(1);
    expect(global.fetch.mock.calls[0][0].url).toContain('/health/live');
    global.fetch = originalFetch;
  });
});
