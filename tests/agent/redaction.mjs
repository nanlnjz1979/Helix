export const MAX_REDACTED_TEXT_BYTES = 12 * 1024;

const safeEnvironmentKeys = new Set([
  'HELIX_API_BASE_URL',
  'HELIX_WEB_BASE_URL',
  'HELIX_LOAD_REQUESTS',
  'HELIX_LOAD_CONCURRENCY',
  'HELIX_LOAD_PATH',
  'QWESDK_DIR'
]);

export function redactText(value) {
  const text = String(value ?? '');
  const redacted = text
    .replace(/Authorization:\s*Bearer\s+\S+/gi, 'Authorization: Bearer [REDACTED]')
    .replace(
      /((?:password|token|secret|cookie|private[_-]?key)\s*[:=]\s*)[^\s,;]+/gi,
      '$1[REDACTED]'
    );
  return Buffer.byteLength(redacted, 'utf8') > MAX_REDACTED_TEXT_BYTES
    ? `${Buffer.from(redacted, 'utf8').subarray(0, MAX_REDACTED_TEXT_BYTES).toString('utf8')}\n[TRUNCATED]`
    : redacted;
}

export function redactEnvironment(env = {}) {
  return Object.fromEntries(
    Object.entries(env).map(([key, value]) => [
      key,
      value == null
        ? '[ABSENT]'
        : safeEnvironmentKeys.has(key)
          ? String(value)
          : '[PRESENT]'
    ])
  );
}
