import { useEffect, useRef, useState } from 'react';

const TERMINAL_STATUSES = new Set(['succeeded', 'failed', 'timed_out', 'cancelled']);
const TERMINAL_EVENTS = new Set(['succeeded', 'failed', 'timed_out', 'cancelled']);

function developmentUserId() {
  try {
    const raw = window.localStorage.getItem('user');
    if (!raw) return undefined;
    const user = JSON.parse(raw);
    return user?.id || user?.userId;
  } catch {
    return undefined;
  }
}

function streamError(message, status) {
  const error = new Error(message);
  if (status !== undefined) error.status = status;
  return error;
}

export function parseSseFrame(frame) {
  let type = 'message';
  let id;
  const data = [];
  frame.replace(/\r\n/g, '\n').split('\n').forEach((line) => {
    if (!line || line.startsWith(':')) return;
    const separator = line.indexOf(':');
    const field = separator === -1 ? line : line.slice(0, separator);
    const value = separator === -1 ? '' : line.slice(separator + 1).replace(/^ /, '');
    if (field === 'event') type = value || 'message';
    if (field === 'id' && !value.includes('\u0000')) id = value;
    if (field === 'data') data.push(value);
  });
  if (!data.length) return null;
  const rawData = data.join('\n');
  let parsedData = rawData;
  try { parsedData = JSON.parse(rawData); } catch { /* Ignore malformed optional payloads. */ }
  return { type, id, data: parsedData, rawData };
}

export function useBacktestEventStream({
  runId,
  enabled,
  onSnapshot,
  onEvent,
  onTerminal,
  onError,
  reconnectDelayMs = 500,
  maxReconnectDelayMs = 10000
}) {
  const callbacks = useRef({ onSnapshot, onEvent, onTerminal, onError });
  const lastEventIdRef = useRef('');
  const attemptRef = useRef(0);
  const timerRef = useRef(null);
  const controllerRef = useRef(null);
  const mountedRef = useRef(false);
  const streamRunIdRef = useRef(runId);
  const [connectionState, setConnectionState] = useState(enabled ? 'connecting' : 'stopped');
  const [lastEventId, setLastEventId] = useState('');

  callbacks.current = { onSnapshot, onEvent, onTerminal, onError };

  useEffect(() => {
    mountedRef.current = true;
    if (streamRunIdRef.current !== runId) {
      streamRunIdRef.current = runId;
      lastEventIdRef.current = '';
      setLastEventId('');
      attemptRef.current = 0;
    }
    if (!enabled || !runId) {
      setConnectionState('stopped');
      return () => { mountedRef.current = false; };
    }

    let stopped = false;
    const url = `/api/v1/backtests/${encodeURIComponent(runId)}/events`;
    const stop = () => {
      stopped = true;
      if (timerRef.current) window.clearTimeout(timerRef.current);
      timerRef.current = null;
      controllerRef.current?.abort();
      controllerRef.current = null;
      if (mountedRef.current) setConnectionState('stopped');
    };
    const scheduleReconnect = () => {
      if (stopped || timerRef.current) return;
      const delay = Math.min(maxReconnectDelayMs, reconnectDelayMs * (2 ** attemptRef.current));
      attemptRef.current += 1;
      if (mountedRef.current) setConnectionState('reconnecting');
      timerRef.current = window.setTimeout(() => {
        timerRef.current = null;
        connect();
      }, delay);
    };
    const dispatch = (event) => {
      if (event.id) {
        lastEventIdRef.current = event.id;
        attemptRef.current = 0;
        if (mountedRef.current) setLastEventId(event.id);
      }
      const payload = event.data && typeof event.data === 'object' ? event.data : {};
      if (event.type === 'snapshot') callbacks.current.onSnapshot?.(payload);
      else callbacks.current.onEvent?.(event);
      const status = payload.status || (TERMINAL_EVENTS.has(event.type) ? event.type : undefined);
      if (status && TERMINAL_STATUSES.has(String(status).toLowerCase())) {
        callbacks.current.onTerminal?.({ ...event, data: payload });
        stop();
      }
    };
    const connect = async () => {
      if (stopped) return;
      if (mountedRef.current) setConnectionState(attemptRef.current ? 'reconnecting' : 'connecting');
      const controller = new AbortController();
      controllerRef.current = controller;
      const headers = { Accept: 'text/event-stream' };
      const token = window.localStorage.getItem('token');
      const userId = developmentUserId();
      if (token) headers.Authorization = `Bearer ${token}`;
      if (userId) headers['X-Helix-User-Id'] = userId;
      if (lastEventIdRef.current) headers['Last-Event-ID'] = lastEventIdRef.current;
      try {
        const response = await fetch(url, { headers, signal: controller.signal });
        if (!response.ok) {
          const error = streamError(`事件流请求失败（${response.status}）`, response.status);
          callbacks.current.onError?.(error, { retryable: ![401, 403, 404].includes(response.status) });
          if ([401, 403, 404].includes(response.status)) stop();
          else scheduleReconnect();
          return;
        }
        if (!response.body?.getReader) throw streamError('浏览器不支持事件流');
        if (mountedRef.current) setConnectionState('connected');
        const reader = response.body.getReader();
        const decoder = typeof TextDecoder === 'function' ? new TextDecoder() : null;
        const decode = (value) => decoder
          ? decoder.decode(value, { stream: true })
          : typeof value === 'string' ? value
          : Array.from(value || [], (byte) => String.fromCharCode(byte)).join('');
        let buffer = '';
        while (!stopped) {
          const result = await reader.read();
          if (result.done) break;
          buffer += decode(result.value);
          const frames = buffer.replace(/\r\n/g, '\n').split('\n\n');
          buffer = frames.pop() || '';
          frames.map(parseSseFrame).filter(Boolean).forEach(dispatch);
        }
        if (!stopped) scheduleReconnect();
      } catch (error) {
        if (stopped || error?.name === 'AbortError') return;
        callbacks.current.onError?.(error, { retryable: true });
        scheduleReconnect();
      } finally {
        if (controllerRef.current === controller) controllerRef.current = null;
      }
    };
    connect();
    return () => {
      stop();
      mountedRef.current = false;
    };
  }, [enabled, maxReconnectDelayMs, reconnectDelayMs, runId]);

  return { connectionState, lastEventId };
}

export const BACKTEST_TERMINAL_STATUSES = TERMINAL_STATUSES;
