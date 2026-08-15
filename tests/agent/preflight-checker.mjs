import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';

function pushCheck(checks, missing, invalid, item) {
  checks.push(item);
  if (item.status === 'MISSING') missing.push(item.message);
  if (item.status === 'INVALID') invalid.push(item.message);
}

function commandCheck(command, commandExists) {
  return commandExists(command)
    ? { name: command, status: 'AVAILABLE', message: `${command} 可用` }
    : { name: command, status: 'MISSING', message: `${command} 未安装` };
}

function fileCheck(root, relativePath) {
  const exists = fs.existsSync(path.join(root, relativePath));
  return {
    name: relativePath,
    status: exists ? 'AVAILABLE' : 'MISSING',
    message: exists ? `${relativePath} 存在` : `${relativePath} 不存在`
  };
}

function directoryCheck(root, relativePath) {
  const directory = path.join(root, relativePath);
  const exists = fs.existsSync(directory) && fs.statSync(directory).isDirectory();
  return {
    name: relativePath,
    status: exists ? 'AVAILABLE' : 'MISSING',
    message: exists ? `${relativePath} 可用` : `${relativePath} 不存在`
  };
}

function envCheck(env, name) {
  const value = env[name];
  return {
    name,
    status: value ? 'AVAILABLE' : 'MISSING',
    message: value ? `${name} 已设置` : `${name} 未设置`
  };
}

function qweSdkCheck(root, env) {
  const configured = env.QWESDK_DIR ? path.resolve(env.QWESDK_DIR) : null;
  const sibling = path.resolve(root, '..', 'QWeSDK');
  const directory = configured || sibling;
  const exists = fs.existsSync(directory);
  return {
    name: 'QWESDK_DIR',
    status: exists ? 'AVAILABLE' : 'MISSING',
    message: exists ? `QWeSDK 目录可用: ${directory}` : `QWeSDK 目录不存在: ${directory}`
  };
}

function defaultCommandExists(command) {
  return spawnSync('which', [command], { encoding: 'utf8' }).status === 0;
}

function requiredCommands(suite) {
  if (suite.kind === 'backend-unit') return ['mvn'];
  if (suite.kind === 'worker-security') return ['python3'];
  if (suite.kind === 'browser-e2e') return ['npm'];
  if (suite.kind === 'api-smoke' || suite.kind === 'performance-smoke') return ['node'];
  if (suite.kind === 'container-security') return ['node'];
  if (Array.isArray(suite.command) && suite.command.length > 0) return [suite.command[0]];
  return [];
}

export function checkEnvironment({
  root,
  profile,
  suites,
  env = process.env,
  commandExists = defaultCommandExists
}) {
  const checks = [];
  const missing = [];
  const invalid = [];
  const criticalMissing = [];

  for (const suite of suites) {
    const suiteMissingBefore = missing.length;
    for (const command of requiredCommands(suite)) {
      pushCheck(checks, missing, invalid, commandCheck(command, commandExists));
    }

    if (suite.id === 'backend-unit') {
      pushCheck(checks, missing, invalid, fileCheck(root, 'scripts/helix-java21.sh'));
    }
    if (
      suite.id === 'frontend-unit'
      || suite.id === 'frontend-typecheck'
      || suite.id === 'frontend-build'
      || suite.id === 'browser-e2e'
    ) {
      pushCheck(checks, missing, invalid, directoryCheck(root, 'frontend/node_modules'));
    }
    if (suite.id === 'contract') {
      pushCheck(checks, missing, invalid, fileCheck(root, 'tests/contract/validate-schemas.mjs'));
      pushCheck(checks, missing, invalid, fileCheck(root, 'docs/current/api/openapi.yaml'));
      pushCheck(checks, missing, invalid, fileCheck(root, 'frontend/src/generated/helix-api.d.ts'));
    }
    if (suite.id === 'runner-unit') {
      pushCheck(checks, missing, invalid, fileCheck(root, 'tests/runner/run-release-gate.test.mjs'));
    }
    if (suite.id === 'worker-security' || suite.id === 'container-security') {
      pushCheck(checks, missing, invalid, qweSdkCheck(root, env));
    }
    if (suite.id === 'api-smoke' || suite.id === 'performance-smoke') {
      pushCheck(checks, missing, invalid, envCheck(env, 'HELIX_API_BASE_URL'));
    }

    if (suite.critical && missing.length > suiteMissingBefore) {
      criticalMissing.push(...missing.slice(suiteMissingBefore));
    }
  }

  let status = 'READY';
  if (invalid.length > 0 || criticalMissing.length > 0) {
    status = 'BLOCKED';
  } else if (missing.length > 0) {
    status = 'READY_WITH_SKIPS';
  }

  return {
    status,
    checks,
    missing: [...new Set(missing)],
    invalid: [...new Set(invalid)],
    criticalMissing: [...new Set(criticalMissing)]
  };
}
