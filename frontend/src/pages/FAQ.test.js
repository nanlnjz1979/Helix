import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import FAQ, { SECTIONS } from './FAQ';

function renderFAQ(initialEntry = '/faq') {
  return render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <FAQ />
    </MemoryRouter>
  );
}

test('renders every section and question', () => {
  renderFAQ();
  for (const title of ['账户与登录', '策略与模板', '回测', '数据', '积分与权益', '遇到问题']) {
    expect(screen.getByRole('heading', { name: title })).toBeInTheDocument();
  }
  expect(screen.getByText('如何注册 Helix 账号？')).toBeInTheDocument();
  expect(screen.getByText('积分是什么？可以提现吗？')).toBeInTheDocument();
});

test('search narrows to matching questions and drops empty sections', async () => {
  renderFAQ();
  await userEvent.type(screen.getByLabelText('搜索'), 'MFA');

  expect(screen.getByText('如何开启两步验证（MFA）？')).toBeInTheDocument();
  expect(screen.queryByText('如何注册 Helix 账号？')).not.toBeInTheDocument();
  // 「策略与模板」下没有一条命中，整个分组应消失
  expect(screen.queryByRole('heading', { name: '策略与模板' })).not.toBeInTheDocument();
});

test('search with no match shows the empty hint', async () => {
  renderFAQ();
  await userEvent.type(screen.getByLabelText('搜索'), 'zzz不存在的词');
  expect(screen.getByText(/没有匹配的问题/)).toBeInTheDocument();
});

test('deep link expands the target question', async () => {
  renderFAQ('/faq#q-points-refund');
  // 命中时该题的答案才会挂载
  expect(await screen.findByText(/平台、Worker 或数据服务故障导致的失败/)).toBeInTheDocument();
});

test('each question exposes a stable anchor id', () => {
  renderFAQ();
  expect(screen.getByText('忘记密码怎么办？')).toHaveAttribute('id', 'q-forgot-password');
  expect(screen.getByText('提交回测被拒绝了，是什么原因？')).toHaveAttribute('id', 'q-run-rejected');
});

test('copies a deep link for an opened question', async () => {
  const writeText = jest.fn().mockResolvedValue();
  Object.assign(navigator, { clipboard: { writeText } });

  renderFAQ('/faq#q-forgot-password');
  await userEvent.click(
    await screen.findByRole('button', { name: '复制「忘记密码怎么办？」的链接' })
  );

  expect(writeText).toHaveBeenCalledWith(expect.stringContaining('#q-forgot-password'));
});

// 回归护栏：这些说法没有依据（PRODUCT.md 要求不得作无据承诺，原文见 docs/Helix-设计文档.html），已从 FAQ 移除，
// 不要因为后续编辑又把它们加回来。
// 注意检查的是导出数据而非 DOM —— 收起的折叠项不会出现在渲染结果里。
test('does not reintroduce unsupported claims', () => {
  const allText = SECTIONS
    .flatMap((section) => section.items)
    .map((item) => `${item.question} ${item.answer}`)
    .join('\n');

  const banned = [
    '毫秒',                 // 行情时效承诺
    '无条件退款',            // 无据的对外承诺
    '30天',                 // 同上
    'lianghuaquant',        // 非 Helix 品牌
    '自动交易',              // 未实现的实盘自动交易
    '实盘',
    '付费版',
    '免费版',
    '会员中心',
    '开发者中心',
    'JavaScript',           // 策略是 Python
  ];
  for (const phrase of banned) {
    expect(allText).not.toContain(phrase);
  }
});

test('every question has a unique anchor id', () => {
  const ids = SECTIONS.flatMap((section) => section.items).map((item) => item.id);
  expect(new Set(ids).size).toBe(ids.length);
});
