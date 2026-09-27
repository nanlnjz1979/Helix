const assert = require('node:assert/strict');
const path = require('node:path');
const test = require('node:test');
const { loadConfigFromFile } = require('vite');

test('Vite proxies Helix API paths to the configured Java target', async () => {
  const previousTarget = process.env.VITE_HELIX_JAVA_API_TARGET;
  process.env.VITE_HELIX_JAVA_API_TARGET = 'http://127.0.0.1:8082';

  try {
    const loaded = await loadConfigFromFile(
      { command: 'serve', mode: 'development' },
      path.resolve('frontend/vite.config.js')
    );
    const proxy = loaded.config.server.proxy;

    assert.equal(proxy['/api/v1'].target, 'http://127.0.0.1:8082');
    assert.equal(proxy['/health'].target, 'http://127.0.0.1:8082');
    assert.equal(loaded.config.server.host, '0.0.0.0');
    assert.equal(loaded.config.appType, 'spa');
  } finally {
    if (previousTarget === undefined) delete process.env.VITE_HELIX_JAVA_API_TARGET;
    else process.env.VITE_HELIX_JAVA_API_TARGET = previousTarget;
  }
});
