import { FACTOR_FIELD_NAMES, MARKET_FIELD_NAMES } from '../constants/factorFieldNames';

// 字段白名单以跨仓库契约（factor-research/1.1.0）为唯一来源，
// 派生文件由契约生成，见 constants/factorFieldNames.js 的说明。
const FIELDS = new Set(FACTOR_FIELD_NAMES.length ? FACTOR_FIELD_NAMES : MARKET_FIELD_NAMES);
const WINDOWS = new Set(['lag', 'rolling_mean', 'rolling_std']);
const CROSS_SECTIONAL = new Set(['rank', 'zscore']);

export function parseFactorExpression(source) {
  if (typeof source !== 'string' || !source.trim() || source.length > 2048) {
    throw new Error('公式为空或长度超过 2048 个字符');
  }
  const tokens = [];
  const matcher = /\s*(?:(\d+(?:\.\d*)?|\.\d+)(?:([eE][+-]?\d+))?|([A-Za-z_][A-Za-z0-9_]*)|(.))/gy;
  let offset = 0;
  while (offset < source.length) {
    matcher.lastIndex = offset;
    const match = matcher.exec(source);
    if (!match) throw new Error('公式包含不支持的字符');
    offset = matcher.lastIndex;
    if (match[1]) tokens.push({ type: 'number', value: Number(match[1] + (match[2] || '')) });
    else if (match[3]) tokens.push({ type: 'name', value: match[3] });
    else if (!/\s/.test(match[4])) tokens.push({ type: 'symbol', value: match[4] });
  }
  let position = 0;
  const peek = (value) => tokens[position]?.value === value;
  const take = () => tokens[position++];
  const require = (value) => {
    if (!peek(value)) throw new Error(`公式缺少 ${value}`);
    take();
  };
  const assertDepth = (depth) => {
    if (depth > 16) throw new Error('公式嵌套深度不能超过 16');
  };

  function parsePrimary(depth) {
    assertDepth(depth);
    const token = take();
    if (!token) throw new Error('公式不完整');
    if (token.type === 'number') {
      if (!Number.isFinite(token.value)) throw new Error('数值必须是有限数字');
      return { op: 'literal', value: token.value };
    }
    if (token.value === '(') {
      const value = parseExpression(depth + 1);
      require(')');
      return value;
    }
    if (token.type !== 'name') throw new Error('公式包含不支持的语法');
    if (FIELDS.has(token.value)) return { op: 'field', name: token.value };
    if (!WINDOWS.has(token.value) && !CROSS_SECTIONAL.has(token.value)) throw new Error(`字段或函数 ${token.value} 不在白名单中`);
    require('(');
    const value = parseExpression(depth + 1);
    if (WINDOWS.has(token.value)) {
      require(',');
      const window = take();
      if (!window || window.type !== 'number' || !Number.isInteger(window.value) || window.value < 1 || window.value > 252) {
        throw new Error('窗口必须是 1 到 252 的整数');
      }
      require(')');
      return { op: token.value, value, window: window.value };
    }
    require(')');
    return { op: token.value, value };
  }

  function parseUnary(depth) {
    assertDepth(depth);
    if (peek('+') || peek('-')) {
      const op = take().value === '+' ? 'positive' : 'negative';
      return { op, value: parseUnary(depth + 1) };
    }
    return parsePrimary(depth);
  }

  function parseTerm(depth) {
    let left = parseUnary(depth);
    while (peek('*') || peek('/')) {
      const op = take().value === '*' ? 'mul' : 'div';
      left = { op, left, right: parseUnary(depth + 1) };
      assertDepth(depth);
    }
    return left;
  }

  function parseExpression(depth) {
    let left = parseTerm(depth);
    while (peek('+') || peek('-')) {
      const op = take().value === '+' ? 'add' : 'sub';
      left = { op, left, right: parseTerm(depth + 1) };
      assertDepth(depth);
    }
    return left;
  }

  const expression = parseExpression(1);
  if (position !== tokens.length) throw new Error('公式包含多余内容');
  return expression;
}
