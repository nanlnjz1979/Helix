import React from 'react';
import { MemoryRouter } from 'react-router-dom';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import Glossary from './Glossary';
import ErrorCodes from './ErrorCodes';
import PointsGuide from './PointsGuide';
import CostsGuide from './CostsGuide';
import ExpressionBuilder, { parseIndicator } from './ExpressionBuilder';

describe('帮助文档页（术语表 / 错误码 / 积分说明）', () => {
  test('术语表渲染核心术语与回测状态', () => {
    render(<MemoryRouter><Glossary /></MemoryRouter>);
    expect(screen.getByText('核心术语')).toBeInTheDocument();
    expect(screen.getByText('回测状态')).toBeInTheDocument();
    expect(screen.getByText('策略版本')).toBeInTheDocument();
    expect(screen.getByText('timed_out')).toBeInTheDocument();
  });

  test('错误码对照渲染错误码与说明', () => {
    render(<MemoryRouter><ErrorCodes /></MemoryRouter>);
    expect(screen.getByText('POINTS_INSUFFICIENT')).toBeInTheDocument();
    expect(screen.getByText('可用积分不足，无法提交回测')).toBeInTheDocument();
  });

  test('积分说明强调「积分不是钱」并说明流程', () => {
    render(<MemoryRouter><PointsGuide /></MemoryRouter>);
    expect(screen.getByText('积分不是钱。')).toBeInTheDocument();
    expect(screen.getByText('一次回测的积分流程')).toBeInTheDocument();
  });

  test('回测成本口径列出固定费率与滑点', () => {
    render(<MemoryRouter><CostsGuide /></MemoryRouter>);
    expect(screen.getByText('回测成本口径')).toBeInTheDocument();
    // 费率写死是当前口径，别改成「可配置」的措辞
    expect(screen.getByText('成交额 × 万分之 1')).toBeInTheDocument();
    expect(screen.getByText('仅卖出')).toBeInTheDocument();
    expect(screen.getByText('0.01 元/股')).toBeInTheDocument();
  });

  test('表达式生成器按约定切出输入列与输出列', () => {
    // kdj(close, k, d, j) + outputs「k、d、j」→ 末 3 个是输出列
    expect(parseIndicator({ expression: 'kdj(close, k, d, j)', outputs: 'k、d、j', override: '' }))
      .toEqual({ fn: 'kdj', inputs: ['close'], outputs: ['k', 'd', 'j'], params: '' });
    // override 多出来的那截就是默认数字参数
    expect(parseIndicator({ expression: 'adx(high, low, close, adx)', outputs: 'adx', override: 'adx(high, low, close, adx, 14)' }))
      .toEqual({ fn: 'adx', inputs: ['high', 'low', 'close'], outputs: ['adx'], params: '14' });
    // 解析不出来时返回 null，页面回退到「看指标函数页」
    expect(parseIndicator({ expression: 'weird', outputs: '' })).toBeNull();
  });

  test('表达式生成器渲染选择器与说明', () => {
    render(<MemoryRouter><ExpressionBuilder /></MemoryRouter>);
    expect(screen.getByText('表达式生成器')).toBeInTheDocument();
    expect(screen.getByText('选择指标函数')).toBeInTheDocument();
  });
});
