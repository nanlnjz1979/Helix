jest.mock('http-proxy-middleware', () => ({
  createProxyMiddleware: jest.fn((options) => options)
}));

const { createProxyMiddleware } = require('http-proxy-middleware');
const configureProxy = require('./setupProxy');

test('preserves Java API prefixes when CRA invokes mounted proxy middleware', () => {
  const app = { use: jest.fn() };

  configureProxy(app);

  const javaProxyOptions = createProxyMiddleware.mock.calls[0][0];
  expect(createProxyMiddleware).toHaveBeenCalledTimes(1);
  expect(app.use).toHaveBeenCalledTimes(1);
  expect(javaProxyOptions.pathRewrite('/live', { baseUrl: '/health' })).toBe('/health/live');
  expect(javaProxyOptions.pathRewrite('/templates', { baseUrl: '/api/v1' })).toBe('/api/v1/templates');
});
