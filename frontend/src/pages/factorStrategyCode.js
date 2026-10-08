const BINARY_OPERATORS = new Set(['add', 'sub', 'mul', 'div']);
const UNARY_OPERATORS = new Set(['positive', 'negative']);
const FIELD_NAMES = new Set(['open', 'high', 'low', 'close', 'volume', 'amount', 'turnover', 'outstanding_share', 'returns']);
const WINDOW_OPERATORS = new Set(['lag', 'rolling_mean', 'rolling_std']);
const CROSS_SECTIONAL_OPERATORS = new Set(['rank', 'zscore']);
const REBALANCE_FREQUENCIES = new Set(['daily', 'weekly', 'monthly']);

export const FACTOR_STRATEGY_ENTRY_POINT = 'qwesdk_script_v1';

function validateExpression(node, depth = 0) {
  if (!node || typeof node !== 'object' || Array.isArray(node) || depth > 16) {
    throw new Error('因子表达式包含不支持的节点');
  }
  if (node.op === 'literal') {
    if (typeof node.value !== 'number' || !Number.isFinite(node.value)) throw new Error('因子表达式包含不支持的节点');
    return;
  }
  if (node.op === 'field') {
    if (!FIELD_NAMES.has(node.name)) throw new Error('因子表达式包含不支持的节点');
    return;
  }
  if (UNARY_OPERATORS.has(node.op) || CROSS_SECTIONAL_OPERATORS.has(node.op)) {
    validateExpression(node.value, depth + 1);
    return;
  }
  if (WINDOW_OPERATORS.has(node.op)) {
    if (!Number.isInteger(node.window) || node.window < 1 || node.window > 252) throw new Error('因子表达式包含不支持的节点');
    validateExpression(node.value, depth + 1);
    return;
  }
  if (BINARY_OPERATORS.has(node.op)) {
    validateExpression(node.left, depth + 1);
    validateExpression(node.right, depth + 1);
    return;
  }
  throw new Error('因子表达式包含不支持的节点');
}

function normalizeSnapshot(snapshot) {
  const factor = snapshot?.factor || {};
  return {
    ...snapshot,
    factorVersionId: snapshot?.factorVersionId || factor.versionId,
    factorHash: snapshot?.factorHash || factor.contentHash || factor.hash,
    expression: snapshot?.expression || factor.expression,
    direction: snapshot?.direction || factor.direction
  };
}

function validateSnapshot(snapshot) {
  if (snapshot?.analysisType !== 'portfolio_backtest'
    || !snapshot.runId || !snapshot.factorVersionId || !snapshot.factorHash
    || !snapshot.expression || !snapshot.dateRange?.start || !snapshot.dateRange?.end
    || !snapshot.dataset?.id || !snapshot.dataset?.version
    || !(snapshot.universe?.type === 'all_observed_symbols'
      || (snapshot.universe?.type === 'index' && snapshot.universe?.indexCode)
      || (snapshot.universe?.type === 'explicit' && Array.isArray(snapshot.universe?.symbols) && snapshot.universe.symbols.length > 0))
    || !REBALANCE_FREQUENCIES.has(snapshot.portfolio?.rebalanceFrequency)
    || !Number.isInteger(snapshot.portfolio?.holdingCount)
    || snapshot.portfolio.holdingCount < 1 || snapshot.portfolio.holdingCount > 200
    || !['ascending', 'descending'].includes(snapshot.direction)) {
    throw new Error('因子回测快照不完整');
  }
  if (snapshot.portfolio.weighting !== 'equal') throw new Error('仅支持等权组合');
  validateExpression(snapshot.expression);
}

function expressionToFormula(node) {
  if (node.op === 'literal') return JSON.stringify(node.value);
  if (node.op === 'field') return node.name;
  if (node.op === 'positive') return `+${expressionToFormula(node.value)}`;
  if (node.op === 'negative') return `-${expressionToFormula(node.value)}`;
  if (CROSS_SECTIONAL_OPERATORS.has(node.op)) return `${node.op}(${expressionToFormula(node.value)})`;
  if (WINDOW_OPERATORS.has(node.op)) return `${node.op}(${expressionToFormula(node.value)}, ${node.window})`;
  const operators = { add: '+', sub: '-', mul: '*', div: '/' };
  return `(${expressionToFormula(node.left)} ${operators[node.op]} ${expressionToFormula(node.right)})`;
}

function formatDeclaration(value) {
  if (Array.isArray(value)) return `[${value.map(formatDeclaration).join(', ')}]`;
  if (value && typeof value === 'object') {
    return `{${Object.entries(value).map(([key, item]) => `${JSON.stringify(key)}: ${formatDeclaration(item)}`).join(', ')}}`;
  }
  return JSON.stringify(value);
}

export function generateFactorStrategyCode(snapshot) {
  const normalized = normalizeSnapshot(snapshot);
  validateSnapshot(normalized);
  const universe = normalized.universe?.type === 'index'
    ? { ...normalized.universe, membershipMode: 'latest_constituents_fixed' }
    : normalized.universe;
  const declaration = {
    contractVersion: '1.0.0',
    formula: expressionToFormula(normalized.expression),
    direction: normalized.direction,
    universe,
    selection: { method: 'top_n', holdingCount: normalized.portfolio.holdingCount },
    rebalance: { frequency: normalized.portfolio.rebalanceFrequency },
    execution: { signalPrice: 'close', entryPrice: 'next_open' },
    sizing: { method: 'equal_weight' }
  };
  const sourceComment = (value) => String(value).replace(/[\r\n\u2028\u2029]/g, ' ');
  return `import m

# Source factor version: ${sourceComment(normalized.factorVersionId)}
# Source run: ${sourceComment(normalized.runId)}
# Source factor hash: ${sourceComment(normalized.factorHash)}
FACTOR_STRATEGY = ${formatDeclaration(declaration)}


def select_stocks():
    return m.factor_strategy.universe_v1(FACTOR_STRATEGY)


def initialize(context):
    m.factor_strategy.initialize_v1(context, FACTOR_STRATEGY)


def handle_data(context, data):
    m.factor_strategy.handle_data_v1(context, data)


def main(runtime):
    return m.factor_strategy.v1(
        runtime, FACTOR_STRATEGY,
        initialize=initialize,
        handle_data=handle_data,
    )
`;
}
