import { runtimeConfig } from './runtimeConfig';

describe('runtimeConfig', () => {
  const originalEnv = process.env;

  beforeEach(() => {
    process.env = { ...originalEnv };
    delete globalThis.__HELIX_RUNTIME_ENV__;
  });

  afterAll(() => {
    process.env = originalEnv;
  });

  test('uses relative API paths by default', () => {
    expect(runtimeConfig.apiBaseUrl).toBe('/api/v1');
    expect(runtimeConfig.healthBaseUrl).toBe('');
  });

  test('prefers Vite values over legacy CRA values', () => {
    globalThis.__HELIX_RUNTIME_ENV__ = {
      VITE_API_BASE_URL: 'https://vite.example/api/v1',
      VITE_HEALTH_BASE_URL: 'https://vite.example',
      REACT_APP_API_BASE_URL: 'https://cra.example/api/v1',
      REACT_APP_HEALTH_BASE_URL: 'https://cra.example'
    };

    expect(runtimeConfig.apiBaseUrl).toBe('https://vite.example/api/v1');
    expect(runtimeConfig.healthBaseUrl).toBe('https://vite.example');
  });

  test('supports legacy CRA values when Vite values are absent', () => {
    process.env.REACT_APP_API_BASE_URL = 'https://legacy.example/api/v1';
    process.env.REACT_APP_HEALTH_BASE_URL = 'https://legacy.example';

    expect(runtimeConfig.apiBaseUrl).toBe('https://legacy.example/api/v1');
    expect(runtimeConfig.healthBaseUrl).toBe('https://legacy.example');
  });
});
