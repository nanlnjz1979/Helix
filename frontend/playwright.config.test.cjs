const test = require('node:test');
const assert = require('node:assert/strict');

const config = require('./playwright.config.cjs');

test('Playwright owns the Test Agent API lifecycle', () => {
  assert.ok(Array.isArray(config.webServer), 'webServer must declare both local services');

  const agentServer = config.webServer.find((server) => server.url === 'http://127.0.0.1:3010/health');
  assert.ok(agentServer, 'Test Agent API must be available before browser tests start');
  assert.match(agentServer.command, /tests[\\/]web-agent-server\.mjs/);
  assert.equal(agentServer.reuseExistingServer, true);
});
