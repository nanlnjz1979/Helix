import React from 'react';
import { MemoryRouter } from 'react-router-dom';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import { Terms, Privacy, TERMS_SECTIONS, PRIVACY_SECTIONS } from './PublicLegal';

// 法务页没有交互，能测的是「结构完整」：章节一条不少、强调标记真的生效、两页互链。
// 逐条比对固定文案意义不大——文案会改，但漏掉一整节是要出事的。
describe('公开法务页（草稿）', () => {
  test('服务条款逐节渲染，章节数组里的一条都不能少', () => {
    render(<MemoryRouter><Terms /></MemoryRouter>);

    expect(screen.getByRole('heading', { level: 1, name: '服务条款' })).toBeInTheDocument();
    TERMS_SECTIONS.forEach((section) => {
      expect(screen.getByRole('heading', { level: 2, name: section.heading })).toBeInTheDocument();
    });
  });

  test('隐私政策逐节渲染，章节数组里的一条都不能少', () => {
    render(<MemoryRouter><Privacy /></MemoryRouter>);

    expect(screen.getByRole('heading', { level: 1, name: '隐私政策' })).toBeInTheDocument();
    PRIVACY_SECTIONS.forEach((section) => {
      expect(screen.getByRole('heading', { level: 2, name: section.heading })).toBeInTheDocument();
    });
  });

  test('正文里的 **加粗** 真的渲染成 strong，而不是原样吐出星号', () => {
    render(<MemoryRouter><Terms /></MemoryRouter>);

    // 「积分不代表现金」是整份条款里最需要被看见的一句，标记没生效就等于被埋在段落里。
    expect(screen.getByText('不代表现金、充值资金、投资收益或可转让资产').tagName).toBe('STRONG');
    expect(screen.queryByText(/\*\*/)).not.toBeInTheDocument();
  });

  test('两页互相可跳转，且都带草稿提示条', () => {
    const { unmount } = render(<MemoryRouter><Terms /></MemoryRouter>);
    expect(screen.getByRole('link', { name: '隐私政策' })).toHaveAttribute('href', '/privacy');
    expect(screen.getByRole('note')).toHaveTextContent('发布前须经法务审核');
    unmount();

    render(<MemoryRouter><Privacy /></MemoryRouter>);
    expect(screen.getByRole('link', { name: '服务条款' })).toHaveAttribute('href', '/terms');
    expect(screen.getByRole('note')).toHaveTextContent('发布前须经法务审核');
  });
});
