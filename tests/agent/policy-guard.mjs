import crypto from 'node:crypto';

const WRITE_TOOLS = new Set([
  'business.create-backtest',
  'business.consume-points',
  'admin.update-user',
  'admin.change-permission'
]);

function auditId() {
  return `audit-${crypto.randomBytes(5).toString('hex')}`;
}

export function createPolicyGuard({ now = () => new Date().toISOString() } = {}) {
  const pending = new Map();
  const records = [];

  function reject(reason, toolId) {
    const event = { type: 'policy-rejected', toolId, reason, timestamp: now() };
    records.push(event);
    return { status: 'REJECTED', reason };
  }

  return {
    validateToolCall(tool = {}, input = {}) {
      if (!tool.id) return reject('工具缺少 ID');
      if (tool.risk !== 'READ_ONLY' && tool.risk !== 'WRITE') return reject('工具风险级别无效', tool.id);
      if (tool.risk === 'READ_ONLY') return { status: 'ALLOWED' };
      if (!WRITE_TOOLS.has(tool.id)) return reject('写工具不在确认白名单', tool.id);
      const token = `confirm-${crypto.randomBytes(16).toString('hex')}`;
      const audit = { auditId: auditId(), toolId: tool.id, input: { ...input }, timestamp: now() };
      pending.set(token, { toolId: tool.id, auditId: audit.auditId });
      records.push({ type: 'confirmation-required', ...audit });
      return {
        status: 'CONFIRMATION_REQUIRED',
        token,
        auditId: audit.auditId,
        impact: tool.impact || '该操作可能修改业务数据或消耗资源'
      };
    },
    confirm(token) {
      const request = pending.get(token);
      if (!request) return { status: 'REJECTED', reason: '确认令牌无效或已使用' };
      pending.delete(token);
      const event = { type: 'confirmation-approved', ...request, timestamp: now() };
      records.push(event);
      return { status: 'CONFIRMED', ...request };
    },
    audit() {
      return records.map((record) => ({ ...record }));
    },
    isWriteTool(id) {
      return WRITE_TOOLS.has(id);
    }
  };
}

export const WRITE_TOOL_IDS = Object.freeze([...WRITE_TOOLS]);
