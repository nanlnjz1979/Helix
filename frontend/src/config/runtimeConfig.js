const getInjectedEnv = () => (
  typeof globalThis !== 'undefined' && globalThis.__HELIX_RUNTIME_ENV__
    ? globalThis.__HELIX_RUNTIME_ENV__
    : {}
);

const readEnv = (name) => {
  const injectedEnv = getInjectedEnv();
  if (injectedEnv[name]) return injectedEnv[name];
  if (typeof process !== 'undefined' && process.env?.[name]) return process.env[name];
  return '';
};

export const runtimeConfig = {
  get apiBaseUrl() {
    return readEnv('VITE_API_BASE_URL')
      || readEnv('REACT_APP_API_BASE_URL')
      || '/api/v1';
  },
  get healthBaseUrl() {
    return readEnv('VITE_HEALTH_BASE_URL')
      || readEnv('REACT_APP_HEALTH_BASE_URL')
      || '';
  }
};

export default runtimeConfig;
