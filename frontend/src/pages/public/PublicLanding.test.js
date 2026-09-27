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
  expect(screen.getByRole('heading', { name: '公开模板' })).toBeInTheDocument();
  expect(screen.getByText('数据版本已锁定')).toBeInTheDocument();
  expect(document.querySelector('.public-page')).toBeInTheDocument();
});
