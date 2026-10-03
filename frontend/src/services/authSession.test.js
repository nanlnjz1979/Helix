import {
  clearAuthSession,
  getAccessToken,
  looksLikeAccessToken,
  redirectToLogin
} from './authSession';

describe('authSession', () => {
  beforeEach(() => {
    window.localStorage.clear();
  });

  test('rejects placeholder tokens like dev', () => {
    expect(looksLikeAccessToken('dev')).toBe(false);
    expect(looksLikeAccessToken('null')).toBe(false);
    window.localStorage.setItem('token', 'dev');
    expect(getAccessToken()).toBeNull();
  });

  test('accepts opaque session tokens used by the app', () => {
    expect(looksLikeAccessToken('access-token')).toBe(true);
    const token = `${'a'.repeat(24)}.${'b'.repeat(24)}`;
    expect(looksLikeAccessToken(token)).toBe(true);
    window.localStorage.setItem('token', token);
    expect(getAccessToken()).toBe(token);
  });

  test('clearAuthSession removes auth keys', () => {
    window.localStorage.setItem('token', 'x');
    window.localStorage.setItem('refreshToken', 'y');
    window.localStorage.setItem('user', '{}');
    clearAuthSession();
    expect(window.localStorage.getItem('token')).toBeNull();
    expect(window.localStorage.getItem('refreshToken')).toBeNull();
    expect(window.localStorage.getItem('user')).toBeNull();
  });

  test('redirectToLogin assigns login url once', () => {
    const assign = jest.fn();
    const original = window.location;
    delete window.location;
    window.location = { pathname: '/sim', search: '', assign };
    redirectToLogin('/sim/sims_1');
    expect(assign).toHaveBeenCalledWith('/login?from=%2Fsim%2Fsims_1');
    window.location = original;
  });
});
