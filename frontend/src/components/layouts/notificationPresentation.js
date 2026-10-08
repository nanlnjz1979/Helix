const notificationTitles = {
  SIMULATOR_ADVANCE_SUCCEEDED: '模拟交易推进完成',
  SIMULATOR_ADVANCE_FAILED: '模拟交易推进失败',
  SIMULATOR_CATCH_UP_FINISHED: '模拟交易批量推进结束',
  SIMULATOR_RISK_MAX_DRAWDOWN_BREACH: '最大回撤风险预警',
  SIMULATOR_RISK_MAX_POSITION_WEIGHT: '持仓比例风险预警'
};

const severityLabels = {
  critical: '严重',
  warning: '提醒',
  info: '提示'
};

const severityTones = {
  critical: 'critical',
  warning: 'warning',
  info: 'info'
};

const stopReasonLabels = {
  COMPLETED: '批量推进已按计划完成',
  CAUGHT_UP: '已推进到当前最新可用交易日',
  MAX_DAYS_REACHED: '已达到本次推进上限',
  NO_NEXT_TRADE_DATE: '当前没有可推进的交易日',
  ADVANCE_FAILED: '推进过程中发生问题，后续交易日未继续处理',
  SESSION_PAUSED: '模拟交易已暂停，批量推进已停止',
  SESSION_STOPPED: '模拟交易已停止，批量推进已结束',
  UNKNOWN: '本次批量推进已停止，请查看模拟交易状态'
};

function detailsOf(notification) {
  return notification?.details && typeof notification.details === 'object'
    ? notification.details
    : {};
}

function dateOf(details) {
  return typeof details.tradeDate === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(details.tradeDate)
    ? details.tradeDate
    : null;
}

function formatAmount(value) {
  const amount = Number(value);
  return Number.isFinite(amount)
    ? new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 }).format(amount)
    : null;
}

function formatPercent(value) {
  const ratio = Number(value);
  return Number.isFinite(ratio)
    ? new Intl.NumberFormat('zh-CN', { style: 'percent', maximumFractionDigits: 2 }).format(ratio)
    : null;
}

function riskDescription(type, message) {
  if (typeof message !== 'string') return '系统检测到风险条件，请查看风险监控了解详情。';

  if (type === 'SIMULATOR_RISK_MAX_DRAWDOWN_BREACH') {
    const match = message.match(/^回撤\s+(-?\d+(?:\.\d+)?)\s+超过阈值\s+(-?\d+(?:\.\d+)?)$/);
    const actual = match && formatPercent(match[1]);
    const limit = match && formatPercent(match[2]);
    if (actual && limit) return `账户累计回撤为 ${actual}，已超过设定上限 ${limit}。`;
  }

  if (type === 'SIMULATOR_RISK_MAX_POSITION_WEIGHT') {
    const match = message.match(/^标的\s+(.+?)\s+权重\s+(-?\d+(?:\.\d+)?)\s+超过阈值\s+(-?\d+(?:\.\d+)?)$/);
    const actual = match && formatPercent(match[2]);
    const limit = match && formatPercent(match[3]);
    if (match && actual && limit) return `${match[1]} 当前持仓比例为 ${actual}，超过设定上限 ${limit}。`;
  }

  return '系统检测到风险条件，请查看风险监控了解详情。';
}

function batchDescription(details) {
  const days = Number(details.completedDays);
  const count = Number.isInteger(days) && days >= 0 ? days : null;
  const reason = typeof details.stopReason === 'string' ? details.stopReason : '';
  const explanation = stopReasonLabels[reason];

  if (reason === 'MAX_DAYS_REACHED' && count !== null) {
    return `本次已完成 ${count} 个交易日，达到设置的推进上限。`;
  }
  if (explanation) return count === null ? `${explanation}。` : `${explanation}，共完成 ${count} 个交易日。`;
  return count === null
    ? '本次批量推进已结束。'
    : `本次批量推进已结束，共完成 ${count} 个交易日。`;
}

export function presentNotification(notification) {
  const type = notification?.type;
  const details = detailsOf(notification);
  const title = notificationTitles[type] || '系统通知';
  let description = '这类通知暂时没有可读说明。';
  let severity = null;
  let severityTone = null;

  if (type === 'SIMULATOR_ADVANCE_SUCCEEDED') {
    const date = dateOf(details);
    const amount = details.valuationComplete === true ? formatAmount(details.totalValue) : null;
    const summary = [];
    if (date) summary.push(`交易日 ${date} 已完成`);
    if (amount) summary.push(`账户估值：${amount}`);
    else if (details.valuationComplete === false) summary.push('本次未生成完整账户估值');
    description = summary.length > 0
      ? `${summary.join('。')}。`
      : '可在模拟交易页面查看最新进度。';
  } else if (type === 'SIMULATOR_ADVANCE_FAILED') {
    const date = dateOf(details);
    description = date
      ? `交易日 ${date} 推进失败，请检查模拟交易运行状态。`
      : '模拟交易推进失败，请检查运行状态后重试。';
  } else if (type === 'SIMULATOR_CATCH_UP_FINISHED') {
    description = batchDescription(details);
  } else if (type === 'SIMULATOR_RISK_MAX_DRAWDOWN_BREACH'
      || type === 'SIMULATOR_RISK_MAX_POSITION_WEIGHT') {
    description = riskDescription(type, details.message);
    severity = severityLabels[details.severity] || null;
    severityTone = severityTones[details.severity] || null;
  }

  return { title, description, severity, severityTone };
}

export function formatNotificationTime(value) {
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? '--'
    : new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' }).format(date);
}
