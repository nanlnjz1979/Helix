import { execFileSync } from 'child_process';
import { generateFactorStrategyCode } from './factorStrategyCode';

const snapshot = {
  analysisType: 'portfolio_backtest',
  runId: 'fr_portfolio_1',
  factorVersionId: 'facv_reversal_1',
  factorHash: 'sha256:reversal',
  direction: 'ascending',
  expression: {
    op: 'negative',
    value: {
      op: 'div',
      left: { op: 'field', name: 'returns' },
      right: { op: 'literal', value: 2 }
    }
  },
  dateRange: { start: '2025-10-01', end: '2026-09-30' },
  dataset: { id: 'cn-stock-daily', version: '2026.09', adjustmentMode: 'none' },
  universe: { type: 'all_observed_symbols' },
  portfolio: { rebalanceFrequency: 'monthly', holdingCount: 30, weighting: 'equal' }
};

test('generates a versioned contract declaration with frozen formula and portfolio rules', () => {
  const code = generateFactorStrategyCode(snapshot);

  expect(code).toContain('# Source factor version: facv_reversal_1');
  expect(code).toContain('# Source run: fr_portfolio_1');
  expect(code).toContain('\n# Source factor version: facv_reversal_1');
  expect(code).toContain('"contractVersion": "1.0.0"');
  expect(code).toContain('"formula": "-(returns / 2)"');
  expect(code).toContain('"direction": "ascending"');
  expect(code).toContain('"type": "all_observed_symbols"');
  expect(code).toContain('"method": "top_n", "holdingCount": 30');
  expect(code).toContain('"frequency": "monthly"');
  expect(code).toContain('"signalPrice": "close", "entryPrice": "next_open"');
  expect(code).toContain('"method": "equal_weight"');
  expect(code).not.toContain('"schemaVersion": "1.0"');
  expect(code).not.toContain('"buy":');
  expect(code).toContain('def select_stocks():');
  expect(code).toContain('def initialize(context):');
  expect(code).toContain('def handle_data(context, data):');
  expect(code).toContain('m.factor_strategy.initialize_v1(context, FACTOR_STRATEGY)');
  expect(code).toContain('m.factor_strategy.handle_data_v1(context, data)');
  expect(code).toContain('return m.factor_strategy.v1(\n        runtime, FACTOR_STRATEGY,');
  expect(code).not.toContain('def _eval_vector(');
});

test('emits syntactically valid, declaration-only Python', () => {
  const code = generateFactorStrategyCode(snapshot);

  expect(() => execFileSync('python3', ['-c', 'import ast,sys; ast.parse(sys.stdin.read())'], {
    input: code,
    stdio: ['pipe', 'pipe', 'pipe']
  })).not.toThrow();
});

test('preserves the index universe from the backtest snapshot', () => {
  const code = generateFactorStrategyCode({
    ...snapshot,
    universe: { type: 'index', indexCode: '000300' }
  });

  expect(code).toContain('"type": "index", "indexCode": "000300"');
});

test('generates a strategy directly from the canonical factor run snapshot', () => {
  const { expression, factorVersionId, factorHash, direction, ...run } = snapshot;
  const code = generateFactorStrategyCode({
    ...run,
    contractVersion: '1.0.0',
    factor: {
      factorId: 'factor-1', versionId: factorVersionId, version: 2,
      contentHash: factorHash, direction, expression
    }
  });

  expect(code).toContain('"contractVersion": "1.0.0"');
  expect(code).toContain('# Source factor version: facv_reversal_1');
  expect(code).toContain('"formula": "-(returns / 2)"');
});

test('rejects snapshots whose factor version or portfolio policy is incomplete', () => {
  expect(() => generateFactorStrategyCode({ ...snapshot, expression: { op: 'call' } }))
    .toThrow('因子表达式包含不支持的节点');
  expect(() => generateFactorStrategyCode({ ...snapshot, portfolio: { ...snapshot.portfolio, weighting: 'factor' } }))
    .toThrow('仅支持等权组合');
  expect(() => generateFactorStrategyCode({ ...snapshot, factorVersionId: '' }))
    .toThrow('因子回测快照不完整');
  expect(() => generateFactorStrategyCode({ ...snapshot, analysisType: 'factor_evaluation' }))
    .toThrow('因子回测快照不完整');
});
