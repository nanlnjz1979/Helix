const allowedChildEnvironment = [
  'PATH',
  'HOME',
  'TMPDIR',
  'TEMP',
  'TMP',
  'JAVA_HOME',
  'CI',
  'NODE_ENV',
  'NODE_OPTIONS',
  'NPM_CONFIG_USER_AGENT',
  'MAVEN_OPTS',
  'PYTHONPATH',
  'HELIX_API_BASE_URL',
  'HELIX_WEB_BASE_URL',
  'HELIX_E2E_CHECK_BACKEND',
  'HELIX_E2E_BACKEND_URL',
  'HELIX_API_TIMEOUT_MS',
  'HELIX_LOAD_REQUESTS',
  'HELIX_LOAD_CONCURRENCY',
  'HELIX_LOAD_PATH',
  'HELIX_LOAD_TIMEOUT_MS',
  'HELIX_LOAD_MAX_P95_MS',
  'HELIX_LOAD_MAX_ERROR_RATE',
  'QWESDK_DIR',
  'HELIX_DB_URL',
  'HELIX_DB_USERNAME',
  'HELIX_DB_PASSWORD',
  'HELIX_API_PORT',
  'HELIX_DEV_USER_HEADER_ENABLED',
  'HELIX_AUTH_SIGNING_SECRET',
  'HELIX_AUTH_ACCESS_TTL_SECONDS',
  'VITE_API_BASE_URL',
  'VITE_HEALTH_BASE_URL',
  'REACT_APP_API_BASE_URL',
  'REACT_APP_HEALTH_BASE_URL',
  'VITE_HELIX_JAVA_API_TARGET',
  'HELIX_JAVA_API_TARGET'
];

export function buildChildEnv(source = process.env, overrides = {}) {
  const childEnv = {};
  for (const name of allowedChildEnvironment) {
    if (source[name] !== undefined) childEnv[name] = String(source[name]);
  }
  for (const [name, value] of Object.entries(overrides)) {
    if (value !== undefined) childEnv[name] = String(value);
  }
  return childEnv;
}
