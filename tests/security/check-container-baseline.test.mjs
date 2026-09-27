import assert from 'node:assert/strict';
import fs from 'node:fs';
import { spawnSync } from 'node:child_process';
import test from 'node:test';

const ROOT = '/Users/nan/git/Helix';
const QWE_ROOT = '/Users/nan/git/QWeSDK';

test('QWeSDK default image passes the fixed-version container baseline', () => {
  const compose = fs.readFileSync(`${QWE_ROOT}/docker/docker-compose.yml`, 'utf8');
  const runtime = fs.readFileSync(`${QWE_ROOT}/docker/docker-compose.runtime.yml`, 'utf8');
  const env = fs.readFileSync(`${QWE_ROOT}/docker/qwesdk-runtime.env`, 'utf8');
  assert.match(compose, /image:\s+qwesdk:1\.0\.3/);
  assert.match(runtime, /QWESDK_IMAGE:-qwesdk:1\.0\.3/);
  assert.match(env, /^QWESDK_IMAGE=qwesdk:1\.0\.3$/m);

  const result = spawnSync(process.execPath, ['tests/security/check-container-baseline.mjs'], {
    cwd: ROOT,
    env: { ...process.env, QWESDK_DIR: QWE_ROOT },
    encoding: 'utf8'
  });

  assert.equal(result.status, 0, `${result.stdout}\n${result.stderr}`);
});
