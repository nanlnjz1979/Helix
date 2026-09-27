import crypto from 'node:crypto';

export const GATEWAY_SECRET = 'local-gateway-contract-secret';

export function buildGatewayRequest({
  runId = 'bt_harness_1',
  idempotencyKey = runId,
  payload = { strategyVersionId: 'sv_1', dataset: { id: 'sample' } },
  secret = GATEWAY_SECRET,
  timestamp = new Date().toISOString()
} = {}) {
  const body = JSON.stringify({ ...payload, schemaVersion: '1.0', runId, requestId: `obx_${runId}` });
  const digest = crypto.createHash('sha256').update(body).digest('hex');
  const signature = crypto.createHmac('sha256', secret).update(body).digest('hex');
  return {
    body,
    headers: {
      'content-type': 'application/json',
      'x-idempotency-key': idempotencyKey,
      'x-payload-sha256': `sha256:${digest}`,
      'x-helix-internal-signature': `sha256=${signature}`,
      'x-timestamp': timestamp
    }
  };
}

export async function postGateway(baseUrl, runId, request = buildGatewayRequest({ runId })) {
  return fetch(`${baseUrl}/v1/backtests/${encodeURIComponent(runId)}`, {
    method: 'POST',
    headers: request.headers,
    body: request.body
  });
}
