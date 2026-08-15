export function missingSuiteStatus({ critical }) {
  return critical ? 'FAILED' : 'SKIPPED';
}
