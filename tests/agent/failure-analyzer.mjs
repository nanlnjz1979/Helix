import fs from 'node:fs';
import { redactText } from './redaction.mjs';

const filePattern = /(?:^|[\s([/\\])([A-Za-z0-9_.\/-]+\.(?:java|ts|tsx|js|mjs|cjs|py))(?:[:(]\d+)?/g;

function outputText({ stdout = '', stderr = '', error = null }) {
  const errorMessage = error instanceof Error ? error.message : String(error || '');
  return redactText([stdout, stderr, errorMessage].filter(Boolean).join('\n'));
}

function likelyFiles(text) {
  return [...new Set([...text.matchAll(filePattern)].map((match) => match[1]))];
}

function makeDiagnosis(category, confidence, message, text, nextActions) {
  return {
    category,
    confidence,
    message,
    evidence: text.split('\n').map((line) => line.trim()).filter(Boolean).slice(0, 3),
    likelyFiles: likelyFiles(text),
    nextActions
  };
}

export function analyzeFailure({ suite, stdout = '', stderr = '', error = null }) {
  const text = outputText({ stdout, stderr, error });
  const lower = text.toLowerCase();
  const context = suite?.label ? `${suite.label} (${suite.id})` : suite?.id || 'unknown suite';

  if (/unknown (?:profile|suite)|未知套件|--only must|expected quick|expected release/i.test(text)) {
    return makeDiagnosis(
      'ARGUMENT_ERROR',
      0.99,
      `${context} 的命令参数无效`,
      text,
      ['检查 profile、套件 id 和 --only 参数拼写']
    );
  }
  if (/enoent|command not found|not found|未安装|不存在|missing dependency/i.test(lower)) {
    return makeDiagnosis(
      'DEPENDENCY_MISSING',
      0.97,
      `${context} 缺少执行依赖或配置文件`,
      text,
      ['检查环境预检结果', '安装缺失依赖后重新执行同一套件']
    );
  }
  if (/econnrefused|connection refused|health check failed|http 503|服务不可用/i.test(lower)) {
    return makeDiagnosis(
      'SERVICE_UNAVAILABLE',
      0.98,
      `${context} 依赖的服务不可用`,
      text,
      ['检查后端/API 是否启动', '执行健康检查并确认数据库处于 ready 状态']
    );
  }
  if (/runtime_stale|runtime version|运行服务版本|版本.*不匹配|服务版本.*旧/i.test(lower)) {
    return makeDiagnosis(
      'RUNTIME_STALE',
      0.99,
      `${context} 连接到的运行服务版本与预期不一致`,
      text,
      ['重启当前 API 服务', '确认 HELIX_EXPECTED_API_VERSION 与服务实际版本一致', '重新运行 runtime-integrity']
    );
  }
  if (/business_fixture_missing|no strategies|no published strategy|no ready dataset|no available points|没有策略|没有 published|没有 ready 数据集|没有可用积分/i.test(lower)) {
    return makeDiagnosis(
      'BUSINESS_FIXTURE_MISSING',
      0.98,
      `${context} 的业务测试数据或测试账号前置条件不完整`,
      text,
      ['检查专用测试账号是否存在', '准备 published 策略、ready 数据集和可用积分', '不要用生产账号替代测试账号']
    );
  }
  if (/permission_regression|normal user can access|越权|普通用户.*管理员/i.test(lower)) {
    return makeDiagnosis(
      'PERMISSION_REGRESSION',
      0.99,
      `${context} 发现权限隔离回归`,
      text,
      ['确认普通用户访问管理员接口必须返回 401 或 403', '检查权限计算和管理员路由守卫', '查看对应接口审计日志']
    );
  }
  if (/product_defect|user-management|user management|admin\/users|用户管理/i.test(lower)) {
    return makeDiagnosis(
      'PRODUCT_DEFECT',
      0.9,
      `${context} 的用户管理业务接口或页面契约不满足预期`,
      text,
      ['确认后端是否实现 /api/v1/admin/users', '确认前端 baseURL 与后端 API 前缀一致', '检查用户列表响应是否包含 users 或 items 数组']
    );
  }
  if (
    /incompatible types|compilation failure|compilation error|cannot find symbol|ts\d{4}|typescript error|编译失败|编译错误/i.test(
      lower
    )
  ) {
    return makeDiagnosis(
      'CODE_COMPILE_ERROR',
      0.96,
      `${context} 存在代码编译或类型错误`,
      text,
      ['定位 likelyFiles 中的代码行', '先单独执行对应模块的编译或类型检查']
    );
  }
  if (/playwright|locator|browser.*failed|page\.goto|expect\(.*\)\.to/i.test(lower)) {
    return makeDiagnosis(
      'E2E_TEST_FAILURE',
      0.94,
      `${context} 的浏览器验收用例失败`,
      text,
      ['检查 Playwright trace、截图和页面服务地址', '单独重跑失败的 spec']
    );
  }
  if (/schema|openapi|contract|required property|契约|校验失败/i.test(lower)) {
    return makeDiagnosis(
      'CONTRACT_VIOLATION',
      0.95,
      `${context} 的接口或数据契约校验失败`,
      text,
      ['检查 schema_version、runId、sequence 和 checksum 等必填字段', '重新运行契约套件']
    );
  }
  if (/sensitive|credential|secret|password=\[redacted\]|token=\[redacted\]|security|越权|容器/i.test(lower)) {
    return makeDiagnosis(
      'SECURITY_REGRESSION',
      0.95,
      `${context} 触发了安全基线或敏感信息检查`,
      text,
      ['移除日志、代码或配置中的敏感信息', '检查 Worker 权限、容器能力和凭据扫描结果']
    );
  }
  if (/assertion|assert |test failed|tests? \d+ failed|failure|失败|expected .* received/i.test(lower)) {
    return makeDiagnosis(
      'UNIT_TEST_FAILURE',
      0.9,
      `${context} 存在测试断言失败`,
      text,
      ['先单独重跑失败测试', '根据断言差异检查实现和 fixture']
    );
  }
  return makeDiagnosis(
    'UNKNOWN_FAILURE',
    0.2,
    `${context} 失败，但本地规则无法安全归类`,
    text,
    ['查看完整 stdout/stderr 日志', '使用原始命令单独重现失败']
  );
}

function readLog(value, root, readFile) {
  if (!value) return '';
  if (typeof value !== 'string') return String(value);
  try {
    return readFile(root ? `${root}/${value}` : value, 'utf8');
  } catch {
    return '';
  }
}

export function diagnoseResults(results, { root = '', readFile = fs.readFileSync } = {}) {
  return results
    .filter((result) => result.status === 'FAILED')
    .map((result) => ({
      suiteId: result.id,
      ...analyzeFailure({
        suite: result,
        stdout: result.stdoutText || readLog(result.stdout, root, readFile),
        stderr: result.stderrText || readLog(result.stderr, root, readFile),
        error: result.error
      })
    }));
}
