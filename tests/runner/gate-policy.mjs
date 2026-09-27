export function missingSuiteStatus({ critical }) {
  return critical ? 'FAILED' : 'SKIPPED';
}

export function planProfile({ profile }) {
  return {
    profile,
    requiresRealBusinessAccount: ['business', 'release', 'full'].includes(profile),
    requiresAdminAccount: ['admin', 'release', 'full'].includes(profile),
    failClosed: ['business', 'admin', 'release', 'full'].includes(profile)
  };
}
