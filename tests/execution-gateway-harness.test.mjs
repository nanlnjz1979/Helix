import test from 'node:test';
import assert from 'node:assert/strict';
import { createExecutionGatewayHarness } from './execution-gateway-harness.mjs';
import {
  GATEWAY_SECRET,
  buildGatewayRequest,
  postGateway
} from './fixtures/execution-gateway-fixture.mjs';

async function withHarness(options, callback) {
  const harness = await createExecutionGatewayHarness({
    port: 0,
    secret: GATEWAY_SECRET,
    ...options
  });
  try {
    return await callback(`http://127.0.0.1:${harness.port}`);
  } finally {
    await harness.close();
  }
}

test('exposes a local readiness response', async () => {
  await withHarness({}, async (baseUrl) => {
    const response = await fetch(`${baseUrl}/health`);
    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), {
      status: 'UP',
      service: 'execution-gateway-harness'
    });
  });
});

test('accepts a correctly signed RunSpec and returns task correlation', async () => {
  await withHarness({}, async (baseUrl) => {
    const response = await postGateway(baseUrl, 'bt_harness_1');
    assert.equal(response.status, 202);
    assert.deepEqual(await response.json(), {
      accepted: true,
      gatewayRequestId: 'gw_bt_harness_1',
      celeryTaskId: 'celery_bt_harness_1',
      queueName: 'backtest'
    });
  });
});

test('rejects an invalid signature without revealing the expected signature', async () => {
  await withHarness({}, async (baseUrl) => {
    const request = buildGatewayRequest({ runId: 'bt_bad_signature', secret: 'wrong-secret' });
    const response = await postGateway(baseUrl, 'bt_bad_signature', request);
    assert.equal(response.status, 401);
    assert.deepEqual(await response.json(), { code: 'INVALID_SIGNATURE' });
  });
});

test('rejects a payload digest mismatch and a path/body run mismatch', async () => {
  await withHarness({}, async (baseUrl) => {
    const digestMismatch = buildGatewayRequest({ runId: 'bt_bad_digest' });
    digestMismatch.headers['x-payload-sha256'] = 'sha256:bad';
    const digestResponse = await postGateway(baseUrl, 'bt_bad_digest', digestMismatch);
    assert.equal(digestResponse.status, 400);
    assert.deepEqual(await digestResponse.json(), { code: 'INVALID_PAYLOAD_SHA256' });

    const mismatch = buildGatewayRequest({ runId: 'bt_body_id' });
    const mismatchResponse = await postGateway(baseUrl, 'bt_path_id', mismatch);
    assert.equal(mismatchResponse.status, 400);
    assert.deepEqual(await mismatchResponse.json(), { code: 'RUN_ID_MISMATCH' });
  });
});

test('replays the same idempotent submission and rejects conflicting reuse', async () => {
  await withHarness({}, async (baseUrl) => {
    const first = buildGatewayRequest({ runId: 'bt_idempotent', idempotencyKey: 'idem-1' });
    const firstResponse = await postGateway(baseUrl, 'bt_idempotent', first);
    const replayResponse = await postGateway(baseUrl, 'bt_idempotent', first);
    assert.equal(replayResponse.status, 202);
    assert.deepEqual(await replayResponse.json(), await firstResponse.json());

    const conflict = buildGatewayRequest({
      runId: 'bt_idempotent',
      idempotencyKey: 'idem-1',
      payload: { strategyVersionId: 'sv_other' }
    });
    const conflictResponse = await postGateway(baseUrl, 'bt_idempotent', conflict);
    assert.equal(conflictResponse.status, 409);
    assert.deepEqual(await conflictResponse.json(), { code: 'IDEMPOTENCY_CONFLICT' });
  });
});

test('injects a first-attempt failure and accepts the retry', async () => {
  await withHarness({ failFirst: 1 }, async (baseUrl) => {
    const request = buildGatewayRequest({ runId: 'bt_fail_first' });
    const first = await postGateway(baseUrl, 'bt_fail_first', request);
    assert.equal(first.status, 503);
    assert.deepEqual(await first.json(), { code: 'GATEWAY_INJECTED_FAILURE' });

    const retry = await postGateway(baseUrl, 'bt_fail_first', request);
    assert.equal(retry.status, 202);
    assert.equal((await retry.json()).accepted, true);
  });
});
