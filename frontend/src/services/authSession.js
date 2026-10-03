/** Browser auth session helpers for Helix access/refresh tokens. */

const PLACEHOLDER_TOKENS = new Set(['dev', 'null', 'undefined', 'true', 'false']);

export function looksLikeAccessToken(token) {
  if (!token || typeof token !== 'string') return false;
  if (PLACEHOLDER_TOKENS.has(token.trim())) return false;
  // Reject ultra-short placeholders; tests may use opaque stubs like "access-token".
  return token.trim().length >= 8;
}

export function getAccessToken() {
  const token = window.localStorage.getItem('token');
  return looksLikeAccessToken(token) ? token : null;
}

export function clearAuthSession() {
  window.localStorage.removeItem('token');
  window.localStorage.removeItem('refreshToken');
  window.localStorage.removeItem('user');
}

export function redirectToLogin(fromPath) {
  if (typeof window === 'undefined') return;
  const path = fromPath || `${window.location.pathname}${window.location.search || ''}`;
  const target = path && !path.startsWith('/login')
    ? `/login?from=${encodeURIComponent(path)}`
    : '/login';
  if (!window.location.pathname.startsWith('/login')) {
    window.location.assign(target);
  }
}
