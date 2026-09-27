import assert from 'node:assert/strict';
import test from 'node:test';
import { buildChildEnv } from './process-env.mjs';

test('passes only approved runtime variables and explicit overrides to child processes', () => {
  const childEnv = buildChildEnv({
    PATH: '/bin',
    HOME: '/tmp/home',
    HELIX_API_BASE_URL: 'http://localhost:8080',
    HELIX_API_TIMEOUT_MS: '2500',
    HELIX_BUSINESS_EMAIL: 'qa@example.com',
    HELIX_BUSINESS_PASSWORD: 'business-secret',
    HELIX_BUSINESS_START_DATE: '2024-01-01',
    HELIX_LOAD_TIMEOUT_MS: '3000',
    HELIX_LOAD_MAX_P95_MS: '750',
    HELIX_LOAD_MAX_ERROR_RATE: '0.05',
    VITE_API_BASE_URL: 'https://api.example.test',
    REACT_APP_HEALTH_BASE_URL: 'https://health.example.test',
    HELIX_DB_PASSWORD: 'db-secret',
    TOKEN: 'secret-token'
  }, {
    HELIX_RELEASE_GATE_REPORT_ROOT: '/tmp/report'
  });

  assert.equal(childEnv.PATH, '/bin');
  assert.equal(childEnv.HELIX_API_BASE_URL, 'http://localhost:8080');
  assert.equal(childEnv.HELIX_API_TIMEOUT_MS, '2500');
  assert.equal(childEnv.HELIX_BUSINESS_EMAIL, 'qa@example.com');
  assert.equal(childEnv.HELIX_BUSINESS_PASSWORD, 'business-secret');
  assert.equal(childEnv.HELIX_BUSINESS_START_DATE, '2024-01-01');
  assert.equal(childEnv.HELIX_LOAD_TIMEOUT_MS, '3000');
  assert.equal(childEnv.HELIX_LOAD_MAX_P95_MS, '750');
  assert.equal(childEnv.HELIX_LOAD_MAX_ERROR_RATE, '0.05');
  assert.equal(childEnv.VITE_API_BASE_URL, 'https://api.example.test');
  assert.equal(childEnv.REACT_APP_HEALTH_BASE_URL, 'https://health.example.test');
  assert.equal(childEnv.HELIX_DB_PASSWORD, 'db-secret');
  assert.equal(childEnv.HELIX_RELEASE_GATE_REPORT_ROOT, '/tmp/report');
  assert.equal(Object.hasOwn(childEnv, 'TOKEN'), false);
});
