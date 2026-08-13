const { createProxyMiddleware } = require('http-proxy-middleware');

module.exports = function(app) {
  const javaTarget = process.env.HELIX_JAVA_API_TARGET || 'http://localhost:8080';

  app.use(
    ['/health', '/api/v1'],
    createProxyMiddleware({
      target: javaTarget,
      changeOrigin: true,
      pathRewrite: (path, request) => `${request.baseUrl}${path}`,
    })
  );

  app.use(
    '/api',
    createProxyMiddleware({
      target: process.env.HELIX_LEGACY_API_TARGET || 'http://localhost:5001',
      changeOrigin: true,
    })
  );
};
