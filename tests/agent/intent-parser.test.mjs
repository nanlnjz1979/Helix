import assert from 'node:assert/strict';
import test from 'node:test';
import { parseIntent } from './intent-parser.mjs';

test('parses strategy, admin, backtest, and runtime intent', () => {
  assert.equal(parseIntent({ question: '管理员用户管理登录失败' }).domain, 'permissions');
  assert.equal(parseIntent({ question: '策略列表加载失败' }).preferredScenarioId, 'strategy-catalog');
  assert.equal(parseIntent({ question: '回测结果和结算异常' }).preferredScenarioId, 'backtest-result-and-settlement');
  assert.equal(parseIntent({ question: '服务 readiness 失败' }).preferredScenarioId, 'runtime-health-and-version');
});
