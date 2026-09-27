import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const javaTarget = env.VITE_HELIX_JAVA_API_TARGET
    || env.HELIX_JAVA_API_TARGET
    || 'http://127.0.0.1:8082';
  const runtimeEnv = {
    VITE_API_BASE_URL: env.VITE_API_BASE_URL || '',
    VITE_HEALTH_BASE_URL: env.VITE_HEALTH_BASE_URL || '',
    REACT_APP_API_BASE_URL: env.REACT_APP_API_BASE_URL || '',
    REACT_APP_HEALTH_BASE_URL: env.REACT_APP_HEALTH_BASE_URL || '',
    VITE_TEST_AGENT_BASE_URL: env.VITE_TEST_AGENT_BASE_URL || '',
    REACT_APP_TEST_AGENT_BASE_URL: env.REACT_APP_TEST_AGENT_BASE_URL || ''
  };

  return {
    plugins: [react({ include: /src\/.*\.[jt]sx?$/ })],
    appType: 'spa',
    define: {
      'globalThis.__HELIX_RUNTIME_ENV__': JSON.stringify(runtimeEnv)
    },
    server: {
      host: '0.0.0.0',
      port: Number(env.PORT || 3002),
      strictPort: false,
      proxy: {
        '/api/v1': {
          target: javaTarget,
          changeOrigin: true
        },
        '/health': {
          target: javaTarget,
          changeOrigin: true
        },
        '/api/test-agent': {
          target: env.VITE_TEST_AGENT_TARGET || 'http://127.0.0.1:3010',
          changeOrigin: true
        }
      }
    },
    esbuild: {
      loader: 'tsx',
      include: /frontend\/src\/.*\.[jt]sx?$/,
      exclude: []
    },
    optimizeDeps: {
      esbuildOptions: {
        loader: {
          '.js': 'jsx'
        }
      }
    },
    preview: {
      host: '0.0.0.0',
      port: Number(env.PORT || 3002),
      strictPort: false
    }
  };
});
