import assert from 'node:assert/strict';
import test from 'node:test';
import { createModelProvider } from './model-provider.mjs';

test('invalid model output is rejected and deterministic planner remains usable', async () => {
  const provider = createModelProvider({ complete: async () => ({ command: 'rm -rf', actions: [] }) });
  assert.equal(await provider.suggest({}), null);
  assert.equal(provider.available(), true);
});

test('provider sends only minimal structured context and accepts safe suggestions', async () => {
  let received;
  const provider = createModelProvider({ complete: async (context) => {
    received = context;
    return { hypotheses: [{ id: 'h-1', statement: 'API 返回错误', confidence: 0.4 }], actions: [{ toolId: 'runtime.health', input: {}, hypothesisId: 'h-1', reason: '检查服务' }] };
  } });
  const result = await provider.suggest({ scenarioId: 'runtime-health-and-version', profile: 'release', password: 'secret', evidence: [{ summary: 'safe' }] });
  assert.equal(result.actions[0].toolId, 'runtime.health');
  assert.equal(received.password, undefined);
  assert.equal(received.evidence[0].summary, 'safe');
});
