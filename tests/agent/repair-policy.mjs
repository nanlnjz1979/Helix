import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';

const DEFAULT_PROTECTED_PATTERNS = Object.freeze([
  /^AGENTS\.md$/,
  /^\.github\//,
  /^backend\/src\/main\/resources\/db\/migration\//,
  /^backend\/src\/main\/java\/com\/helix\/quant\/(?:auth|entitlement|backtest)\//,
  /^frontend\/src\/(?:services|store)\//,
  /^docs\/current\/api\//,
  /^(?:QWeSDK\/|.*(?:worker|docker|container).*)/i
]);

function patchFiles(patchText) {
  return [...String(patchText || '').matchAll(/^diff --git a\/(.+?) b\/(.+?)$/gm)]
    .flatMap((match) => [match[1], match[2]])
    .filter((file) => file !== '/dev/null');
}

function normalizePatchFile(file) {
  const value = String(file || '').replaceAll('\\', '/');
  if (!value || value.startsWith('/') || value === '.' || value.startsWith('../') || value.includes('/../')) {
    return null;
  }
  const normalized = path.posix.normalize(value);
  if (normalized === '.' || normalized.startsWith('../') || normalized.includes('/../')) return null;
  return normalized;
}

function isTestFile(file) {
  return file.startsWith('tests/')
    || file.startsWith('backend/src/test/')
    || file.startsWith('frontend/src/')
      && (file.endsWith('.test.js') || file.endsWith('.test.ts') || file.endsWith('.test.tsx')
        || file.endsWith('.spec.js') || file.endsWith('.spec.ts') || file.endsWith('.spec.tsx'));
}

function isProtected(file, patterns) {
  return patterns.some((pattern) => pattern.test(file));
}

function gitApplyCheck(root, patchText, execFile) {
  const result = execFile('git', ['apply', '--check', '--whitespace=nowarn'], {
    cwd: root,
    input: patchText,
    encoding: 'utf8'
  });
  return result.status === 0
    ? null
    : `git apply --check 失败${result.stderr ? `: ${String(result.stderr).trim()}` : ''}`;
}

export function createRepairPolicy({
  root,
  protectedPatterns = DEFAULT_PROTECTED_PATTERNS,
  execFile = spawnSync
}) {
  const repositoryRoot = path.resolve(root);

  return {
    inspectPatch(patchText, { changedFiles = [], userModifiedFiles = [] } = {}) {
      const text = String(patchText || '');
      if (!text.trim() || text.length > 300 * 1024) {
        return { status: 'REJECTED', files: [], reasons: ['补丁为空或超过 300KB 限制'] };
      }

      const parsed = patchFiles(text).map(normalizePatchFile);
      if (!parsed.length || parsed.some((file) => !file)) {
        return { status: 'REJECTED', files: parsed.filter(Boolean), reasons: ['补丁包含非法仓库路径'] };
      }
      const files = [...new Set(parsed)];
      const reasons = [];

      for (const file of files) {
        const absolute = path.resolve(repositoryRoot, file);
        if (absolute !== repositoryRoot && !absolute.startsWith(`${repositoryRoot}${path.sep}`)) {
          reasons.push(`补丁路径超出仓库根目录: ${file}`);
        }
      }
      if (reasons.length) return { status: 'REJECTED', files, reasons };

      const normalizedChanged = new Set(changedFiles.map(normalizePatchFile).filter(Boolean));
      if (normalizedChanged.size && files.some((file) => !normalizedChanged.has(file))) {
        reasons.push('补丁变更文件与修复上下文不一致');
      }
      const modified = new Set(userModifiedFiles.map(normalizePatchFile).filter(Boolean));
      for (const file of files) {
        if (modified.has(file)) reasons.push(`补丁会覆盖用户未提交改动: ${file}`);
        if (isProtected(file, protectedPatterns)) reasons.push(`命中受保护路径: ${file}`);
        if (isTestFile(file)) reasons.push(`不能自动修改测试文件: ${file}`);
      }

      const gitError = gitApplyCheck(repositoryRoot, text, execFile);
      if (gitError) return { status: 'REJECTED', files, reasons: [...reasons, gitError] };
      return {
        status: reasons.length ? 'REVIEW_REQUIRED' : 'ALLOWED',
        files,
        reasons
      };
    }
  };
}

export const DEFAULT_REPAIR_PROTECTED_PATTERNS = DEFAULT_PROTECTED_PATTERNS;
