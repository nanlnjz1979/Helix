import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { runAutoRepairLoop, runProvider } from './auto-repair-loop.mjs';

const allowedPatch = 'diff --git a/frontend/src/pages/Example.js b/frontend/src/pages/Example.js\n';

function setup(overrides = {}) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-auto-repair-'));
  const calls = [];
  const applied = [];
  const reversed = [];
  const defaults = {
    root,
    profile: 'quick',
    maxAttempts: 2,
    reportRoot: path.join(root, 'reports'),
    runAgent: async (input) => {
      calls.push(input);
      return calls.length === 1
        ? { status: 'FAILED', results: [{ id: 'frontend-unit', status: 'FAILED' }], diagnostics: [{ category: 'UNIT_TEST_FAILURE' }] }
        : { status: 'PASSED', results: [{ id: 'frontend-unit', status: 'PASSED' }] };
    },
    collectLogs: () => ({ files: [] }),
    inspectPatch: () => ({ status: 'ALLOWED', files: ['frontend/src/pages/Example.js'], reasons: [] }),
    provider: async () => ({ status: 'PATCH_READY', summary: 'fix', patch: allowedPatch }),
    applyPatch: async (patch) => applied.push(patch),
    reversePatch: async (patch) => reversed.push(patch)
  };
  return { options: { ...defaults, ...overrides }, calls, applied, reversed };
}

test('report-only mode executes once and does not apply a patch', async () => {
  const fixture = setup();
  const result = await runAutoRepairLoop({ ...fixture.options, autoRepair: false });

  assert.equal(result.status, 'FAILED');
  assert.equal(fixture.calls.length, 1);
  assert.equal(fixture.applied.length, 0);
});

test('auto-repair without a provider stops for review', async () => {
  const fixture = setup({ provider: null });
  const result = await runAutoRepairLoop({ ...fixture.options, autoRepair: true });

  assert.equal(result.status, 'BLOCKED');
  assert.equal(fixture.calls.length, 1);
});

test('blocked test execution stops without asking for a repair', async () => {
  const fixture = setup({
    runAgent: async () => ({
      status: 'BLOCKED',
      results: [{ id: 'business-api', status: 'BLOCKED' }],
      diagnostics: []
    }),
    provider: async () => {
      throw new Error('blocked runs must not call provider');
    }
  });
  const result = await runAutoRepairLoop({ ...fixture.options, autoRepair: true });

  assert.equal(result.status, 'BLOCKED');
  assert.equal(fixture.calls.length, 0);
});

test('unsafe provider patch is not applied', async () => {
  const fixture = setup({
    inspectPatch: () => ({ status: 'REVIEW_REQUIRED', files: ['backend/src/main/java/com/helix/quant/auth/AuthService.java'], reasons: ['protected path'] })
  });
  const result = await runAutoRepairLoop({ ...fixture.options, autoRepair: true });

  assert.equal(result.status, 'REVIEW_REQUIRED');
  assert.equal(fixture.applied.length, 0);
});

test('accepted patch runs targeted and quick regression checks', async () => {
  const fixture = setup();
  const result = await runAutoRepairLoop({ ...fixture.options, autoRepair: true });

  assert.equal(result.status, 'PASSED');
  assert.equal(fixture.calls.length, 3);
  assert.equal(fixture.calls[1].only, 'frontend-unit');
  assert.equal(fixture.calls[2].profile, 'quick');
  assert.equal(fixture.applied.length, 1);
});

test('failed regression reverses only the applied patch', async () => {
  const calls = [];
  const fixture = setup({
    runAgent: async (input) => {
      calls.push(input);
      return calls.length === 1
        ? { status: 'FAILED', results: [{ id: 'frontend-unit', status: 'FAILED' }], diagnostics: [] }
        : { status: 'FAILED', results: [{ id: 'frontend-unit', status: 'FAILED' }], diagnostics: [] };
    }
  });
  const result = await runAutoRepairLoop({ ...fixture.options, autoRepair: true });

  assert.equal(result.status, 'FAILED');
  assert.equal(fixture.reversed.length, 1);
});

test('provider responses containing secrets are blocked', async () => {
  const keyName = ['api', 'Key'].join('');
  const keyValue = '012345678901234567890123';
  const fixture = setup({
    provider: async () => ({
      status: 'PATCH_READY',
      summary: 'unsafe',
      patch: `${allowedPatch}\n+const ${keyName} = "${keyValue}";`
    })
  });
  const result = await runAutoRepairLoop({ ...fixture.options, autoRepair: true });

  assert.equal(result.status, 'BLOCKED');
  assert.equal(fixture.applied.length, 0);
});

test('maxAttempts must be a bounded positive integer', async () => {
  const fixture = setup();

  await assert.rejects(
    runAutoRepairLoop({ ...fixture.options, maxAttempts: 0 }),
    /maxAttempts/
  );
  await assert.rejects(
    runAutoRepairLoop({ ...fixture.options, maxAttempts: 11 }),
    /maxAttempts/
  );
});

test('provider command must be a local executable', () => {
  const result = runProvider('/definitely/not-a-provider', {}, process.cwd());

  assert.equal(result.status, 'BLOCKED');
  assert.match(result.summary, /本地可执行文件/);
});
