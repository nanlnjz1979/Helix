import { typedStrategyClient } from './typedHelixApi';

export async function compileStrategy(strategyId, code, { entryPoint = 'qwesdk_callback_v1', signal } = {}) {
  const timeout = typeof AbortSignal.timeout === 'function' ? AbortSignal.timeout(15000) : undefined;
  const signals = [signal, timeout].filter(Boolean);
  const combined = signals.length > 1 && typeof AbortSignal.any === 'function'
    ? AbortSignal.any(signals)
    : signals[0];
  return typedStrategyClient.compile(strategyId, {
    code: code || '',
    entryPoint
  }, combined);
}

export function compileLogLines(result) {
  const lines = [];
  if (result?.message) lines.push(result.message);
  for (const item of result?.diagnostics || []) {
    const where = item.line ? `第 ${item.line} 行 ` : '';
    lines.push(`${where}${item.code}: ${item.message}`);
  }
  return lines;
}

export function compileArtifact(result) {
  if (result?.status !== 'success') return null;
  return {
    status: result.status,
    codeHash: result.codeHash,
    entryPoint: result.entryPoint,
    symbols: result.symbols || []
  };
}
