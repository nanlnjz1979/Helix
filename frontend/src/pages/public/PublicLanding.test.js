import React from 'react';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import PublicLanding from './PublicLanding';

test('renders the Figma public landing value proposition and primary actions', () => {
  render(
    <MemoryRouter>
      <PublicLanding />
    </MemoryRouter>
  );

  expect(screen.getByRole('heading', { name: /可复现的量化\s+研究与回测/ })).toBeInTheDocument();
  expect(screen.getAllByRole('button', { name: '免费开始研究' })).toHaveLength(2);
  expect(screen.getByRole('button', { name: '登录账号' })).toBeInTheDocument();
  expect(screen.getByRole('heading', { name: '策略模板' })).toBeInTheDocument();
  expect(screen.getByText('数据版本已锁定')).toBeInTheDocument();
  // 首页不再展示任何收益率数字（没有公开接口支撑，编造业绩不合适）
  expect(screen.queryByText(/示例收益|夏普比率|最大回撤/)).not.toBeInTheDocument();
  expect(document.querySelector('.public-page')).toBeInTheDocument();
});
