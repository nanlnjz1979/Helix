/**
 * 数字与金额的统一格式化入口。
 *
 * 改造前各页面各自调 toLocaleString，同一屏能出现五���记法
 * （10,156,341.45 / 1107.9 万 / 208 / +156,341.45 / 0.00%）。
 * 这里收敛成几组语义明确的函数，页面只选合适的那个，不再自己拼。
 *
 * 统一规则：
 *   - 不可计算值（null / undefined / '' / NaN）一律返回 '--'，不返回 0。
 *     对齐设计文档「null 显示 --，不得显示 0」。
 *   - 金额默认两位小数、千分位；百分比按传入的小数位。
 *   - 正负号由调用方决定是否显示，避免各处自己拼 '+'。
 */

/** 不可计算值的统一占位。 */
export const EMPTY = '--';

/** 把入参解析成有限数字；解析不出来返回 null（区别于 0）。 */
function toFiniteNumber(value) {
  if (value === null || value === undefined || value === '') return null;
  if (typeof value === 'number') return Number.isFinite(value) ? value : null;
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

/**
 * 金额：千分位 + 固定两位小数。
 * 例：10156341.45 → '10,156,341.45'
 */
export function formatAmount(value, fractionDigits = 2) {
  const number = toFiniteNumber(value);
  if (number === null) return EMPTY;
  return number.toLocaleString('zh-CN', {
    minimumFractionDigits: fractionDigits,
    maximumFractionDigits: fractionDigits
  });
}

/**
 * 大额紧凑显示，超过 threshold 就换成「万 / 亿」。
 * 例：11079000 → '1107.9 万'
 */
export function formatCompactAmount(value, threshold = 10000) {
  const number = toFiniteNumber(value);
  if (number === null) return EMPTY;
  const absolute = Math.abs(number);
  if (absolute >= 100000000) return `${(number / 100000000).toFixed(2)} 亿`;
  if (absolute >= threshold) return `${(number / 10000).toFixed(1)} 万`;
  return formatAmount(number);
}

/**
 * 百分比。入参是小数比率（0.0156 → '1.56%'），与 API 的比率口径一致。
 * sign 为 true 时强制带正负号。
 */
export function formatPercent(value, { fractionDigits = 2, sign = false } = {}) {
  const number = toFiniteNumber(value);
  if (number === null) return EMPTY;
  const percent = number * 100;
  const body = `${Math.abs(percent).toFixed(fractionDigits)}%`;
  if (!sign) return `${percent < 0 ? '-' : ''}${body}`;
  return `${percent >= 0 ? '+' : '-'}${body}`;
}

/**
 * 整数计数：积分、数量、条数。不补小数位。
 * 例：208 → '208'
 */
export function formatInteger(value) {
  const number = toFiniteNumber(value);
  if (number === null) return EMPTY;
  return number.toLocaleString('zh-CN', { maximumFractionDigits: 0 });
}

/**
 * 计数值：千分位，最多保留两位小数但不补零。
 * 积分、余额这类接口返回 number 的字段用它，既不丢小数也不显示多余的小数位。
 */
export function formatCount(value) {
  const number = toFiniteNumber(value);
  if (number === null) return EMPTY;
  return number.toLocaleString('zh-CN', { maximumFractionDigits: 2 });
}

/**
 * 小数比率原样输出（用于需要保留原始精度的场景，如 0.094）。
 */
export function formatRatio(value, fractionDigits = 4) {
  const number = toFiniteNumber(value);
  if (number === null) return EMPTY;
  return number.toFixed(fractionDigits);
}

/**
 * 带符号的金额：正数加 '+'，负数保留 '-'。
 */
export function formatSignedAmount(value, fractionDigits = 2) {
  const number = toFiniteNumber(value);
  if (number === null) return EMPTY;
  const prefix = number >= 0 ? '+' : '';
  return `${prefix}${formatAmount(number, fractionDigits)}`;
}

/**
 * 数值方向：正 → 'is-up'（涨），负 → 'is-down'（跌），0 或不可计算 → ''。
 * 方向色只用于带正负号的数字，状态色另走 --hx-success/--hx-danger。
 */
export function directionTone(value) {
  const number = toFiniteNumber(value);
  if (number === null || number === 0) return '';
  return number > 0 ? 'is-up' : 'is-down';
}
