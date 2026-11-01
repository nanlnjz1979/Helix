import { parseFactorExpression } from './factorExpression';

test('parses the documented factor grammar into a normalized AST', () => {
  expect(parseFactorExpression('rank(close / lag(close, 1) - 1)')).toEqual({
    op: 'rank',
    value: {
      op: 'sub',
      left: {
        op: 'div',
        left: { op: 'field', name: 'close' },
        right: { op: 'lag', value: { op: 'field', name: 'close' }, window: 1 }
      },
      right: { op: 'literal', value: 1 }
    }
  });
});

test.each(['__import__("os")', 'net_profit', 'close.__class__', 'rolling_mean(close, 253)', 'close[0]']) (
  'rejects unsupported factor source %s', (source) => {
    expect(() => parseFactorExpression(source)).toThrow();
  }
);

test('parses contract financial fields into a normalized AST', () => {
  expect(parseFactorExpression('fin_roe_ytd')).toEqual({
    op: 'field',
    name: 'fin_roe_ytd',
  });
});

test('rejects financial fields outside the contract', () => {
  expect(() => parseFactorExpression('fin_not_in_contract')).toThrow();
});
