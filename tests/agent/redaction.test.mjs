import assert from 'node:assert/strict';
import test from 'node:test';
import { redactEnvironment, redactText } from './redaction.mjs';

test('redacts credentials from logs', () => {
  assert.equal(
    redactText('Authorization: Bearer abc123'),
    'Authorization: Bearer [REDACTED]'
  );
  assert.equal(redactText('password=secret-value'), 'password=[REDACTED]');
  assert.equal(redactText('cookie: session=abc'), 'cookie: [REDACTED]');
  assert.equal(redactText('private_key: abc'), 'private_key: [REDACTED]');
});

test('redacts non-safe environment values while preserving safe connection metadata', () => {
  assert.deepEqual(
    redactEnvironment({
      HELIX_API_BASE_URL: 'http://localhost:8080',
      QWESDK_DIR: '/Users/nan/git/QWeSDK',
      TOKEN: 'secret-token',
      DATABASE_PASSWORD: 'secret-password'
    }),
    {
      HELIX_API_BASE_URL: 'http://localhost:8080',
      QWESDK_DIR: '/Users/nan/git/QWeSDK',
      TOKEN: '[PRESENT]',
      DATABASE_PASSWORD: '[PRESENT]'
    }
  );
});
