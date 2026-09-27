import React from 'react';
import { render, screen, act } from '@testing-library/react';
import '@testing-library/jest-dom';
import { useBacktestEventStream } from './useBacktestEventStream';

function responseFrom(chunks, status = 200) {
  let index = 0;
  return {
    ok: status >= 200 && status < 300,
    status,
    body: {
      getReader: () => ({
        read: jest.fn(async () => {
          if (index >= chunks.length) return { done: true, value: undefined };
          const value = chunks[index];
          index += 1;
          return { done: false, value };
        }),
        cancel: jest.fn()
      })
    }
  };
}

async function flushStream() {
  for (let i = 0; i < 12; i += 1) await Promise.resolve();
}

function Harness({ enabled = true, onSnapshot, onEvent, onTerminal, onError }) {
  const state = useBacktestEventStream({
    runId: 'bt_1', enabled, onSnapshot, onEvent, onTerminal, onError,
    reconnectDelayMs: 1
  });
  return <output data-testid="stream-state">{state.connectionState}:{state.lastEventId || ''}</output>;
}

beforeEach(() => {
  jest.useFakeTimers();
  global.fetch = jest.fn();
});

afterEach(() => {
  jest.runOnlyPendingTimers();
  jest.useRealTimers();
  delete global.fetch;
});

test('parses snapshot and progress events, including an event split across chunks', async () => {
  const onSnapshot = jest.fn();
  const onEvent = jest.fn();
  const onError = jest.fn();
  global.fetch.mockResolvedValue(responseFrom([
    'event: snapshot\ndata: {"runId":"bt_1","status":"running","progress":10}\n\n',
    'id: 7\nevent: progress\ndata: {"progress":42,"currentStage":"运行策略"}\n\n'
  ]));

  render(<Harness onSnapshot={onSnapshot} onEvent={onEvent} onError={onError} />);

  await act(async () => { await flushStream(); });
  expect(onSnapshot).toHaveBeenCalledWith(expect.objectContaining({ status: 'running', progress: 10 }));
  expect(onEvent).toHaveBeenCalledWith(expect.objectContaining({ type: 'progress', id: '7', data: { progress: 42, currentStage: '运行策略' } }));
  expect(screen.getByTestId('stream-state')).toHaveTextContent('reconnecting:7');
});

test('reconnects from the last event id after an interrupted stream', async () => {
  global.fetch
    .mockResolvedValueOnce(responseFrom(['id: 4\nevent: progress\ndata: {"progress":20}\n\n']))
    .mockResolvedValueOnce(responseFrom(['id: 5\nevent: succeeded\ndata: {"status":"succeeded","progress":100}\n\n']));
  const onTerminal = jest.fn();

  render(<Harness onTerminal={onTerminal} />);

  await act(async () => { await flushStream(); });
  expect(global.fetch).toHaveBeenCalledWith('/api/v1/backtests/bt_1/events', expect.objectContaining({
    headers: expect.objectContaining({ Accept: 'text/event-stream' })
  }));
  await act(async () => {
    jest.advanceTimersByTime(1);
    await flushStream();
  });
  expect(global.fetch).toHaveBeenLastCalledWith('/api/v1/backtests/bt_1/events', expect.objectContaining({
    headers: expect.objectContaining({ 'Last-Event-ID': '4' })
  }));
  expect(onTerminal).toHaveBeenCalledWith(expect.objectContaining({ data: expect.objectContaining({ status: 'succeeded' }) }));
  expect(screen.getByTestId('stream-state')).toHaveTextContent('stopped:5');
});

test('stops without reconnecting on authorization errors', async () => {
  const onError = jest.fn();
  global.fetch.mockResolvedValue(responseFrom([], 403));

  render(<Harness onError={onError} />);

  await act(async () => { await flushStream(); });
  expect(onError).toHaveBeenCalledWith(expect.objectContaining({ status: 403 }), { retryable: false });
  await act(async () => { jest.advanceTimersByTime(1000); });
  expect(global.fetch).toHaveBeenCalledTimes(1);
  expect(screen.getByTestId('stream-state')).toHaveTextContent('stopped:');
});

test('backs off when the server closes an empty replay without an event id', async () => {
  global.fetch
    .mockResolvedValueOnce(responseFrom(['event: snapshot\ndata: {"status":"running"}\n\n']))
    .mockResolvedValueOnce(responseFrom(['event: snapshot\ndata: {"status":"running"}\n\n']))
    .mockResolvedValueOnce(responseFrom(['event: snapshot\ndata: {"status":"running"}\n\n']));

  render(<Harness />);
  await act(async () => { await flushStream(); });
  expect(global.fetch).toHaveBeenCalledTimes(1);
  await act(async () => { jest.advanceTimersByTime(1); await flushStream(); });
  expect(global.fetch).toHaveBeenCalledTimes(2);
  await act(async () => { jest.advanceTimersByTime(1); await flushStream(); });
  expect(global.fetch).toHaveBeenCalledTimes(2);
  await act(async () => { jest.advanceTimersByTime(2); await flushStream(); });
  expect(global.fetch).toHaveBeenCalledTimes(3);
});
