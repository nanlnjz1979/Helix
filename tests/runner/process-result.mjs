export function summarizeProcessResult(result) {
  const timedOut = result.error?.code === 'ETIMEDOUT';
  return {
    status: result.error || result.status !== 0 ? 'FAILED' : 'PASSED',
    exitCode: result.error ? null : result.status,
    signal: result.signal || null,
    timedOut,
    error: result.error ? result.error.message : null
  };
}
