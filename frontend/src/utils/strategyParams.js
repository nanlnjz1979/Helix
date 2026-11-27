/**
 * 策略参数（StrategyParams）解析与表单值组装。
 *
 * 策略代码里用 `class StrategyParams` 的 `__init__` 声明参数，约定写成
 * `self.name = value # 描述`；描述也允许写在赋值上一行。两者都没有时用参数名
 * 兜底，绝不能因为注释格式让运行时参数从回测请求里静默丢失。
 */

/**
 * 从策略源码解析参数声明。
 *
 * @param {string} code 策略源码
 * @returns {{ name: string, value: unknown, description: string, type: 'number'|'boolean'|'string' }[]}
 *          按声明顺序返回；解析不到返回空数组。
 */
export function parseStrategyParams(code) {
  const parsed = [];
  const classMatch = (code || '').match(/class\s+StrategyParams[\s\S]*?def\s+__init__\(self\):([\s\S]*?)(?=\n\S|$)/);
  if (!classMatch || !classMatch[1]) return parsed;
  let previousComment = '';
  classMatch[1].split('\n').forEach((line) => {
    const trimmed = line.trim();
    if (trimmed.startsWith('#')) {
      previousComment = trimmed.replace(/^#\s*/, '').trim();
      return;
    }
    const matched = line.match(/self\.(\w+)\s*=\s*([^#]+?)(?:\s*#\s*(.*))?$/);
    if (!matched) {
      previousComment = '';
      return;
    }
    const [, name, valueRaw, inlineDescription] = matched;
    const raw = (valueRaw || '').trim();
    const lowered = raw.toLowerCase();
    let value;
    // Python 里的布尔是 True/False（首字母大写），大小写都要认——否则会当成字符串传下去，
    // 策略拿到的就是 "True" 而不是 True。
    if (lowered === 'true') value = true;
    else if (lowered === 'false') value = false;
    else if (raw !== '' && !Number.isNaN(Number(raw))) value = Number(raw);
    else value = raw.replace(/'/g, '');
    parsed.push({
      name,
      value,
      description: (inlineDescription || previousComment || name).trim(),
      type: typeof value
    });
    previousComment = '';
  });
  return parsed;
}

/** 按声明类型把值规范化，避免从已保存参数里取到字符串形态的数字/布尔。 */
export function coerceStrategyParamValue(value, type) {
  if (type === 'number') {
    const number = Number(value);
    return Number.isFinite(number) ? number : value;
  }
  if (type === 'boolean') return value === true || String(value).toLowerCase() === 'true';
  if (value === null || value === undefined) return '';
  return String(value);
}

/**
 * 表单初值：优先用策略里保存过的值（用户可能改过），没有就用代码里的默认值。
 *
 * @param {ReturnType<typeof parseStrategyParams>} parsed
 * @param {Record<string, unknown>|null|undefined} saved 策略保存的 parameters
 */
export function initialStrategyParamValues(parsed, saved) {
  const source = saved && typeof saved === 'object' && !Array.isArray(saved) ? saved : {};
  return parsed.reduce((acc, parameter) => {
    const raw = Object.prototype.hasOwnProperty.call(source, parameter.name) ? source[parameter.name] : parameter.value;
    acc[parameter.name] = coerceStrategyParamValue(raw, parameter.type);
    return acc;
  }, {});
}

/**
 * 组装最终提交的 parameters。
 *
 * 保留策略里保存的、不属于 StrategyParams 的键（例如 factorBacktest 元数据），
 * 用表单里的值覆盖声明过的参数，并剔除 strategyEntryPoint——页面上有独立下拉框管它，
 * 同一件事出现在两处只会让人不知道以哪个为准。
 */
export function collectStrategyParameters(parsed, edited, saved) {
  const extra = { ...(saved && typeof saved === 'object' && !Array.isArray(saved) ? saved : {}) };
  delete extra.strategyEntryPoint;
  parsed.forEach((parameter) => { delete extra[parameter.name]; });
  const source = edited && typeof edited === 'object' ? edited : {};
  const overrides = {};
  parsed.forEach((parameter) => {
    if (source[parameter.name] !== undefined) overrides[parameter.name] = source[parameter.name];
  });
  return { ...extra, ...overrides };
}
