import React from 'react';
import { MemoryRouter } from 'react-router-dom';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import { Terms, Privacy } from './PublicLegal';

describe('公开法务页（草稿）', () => {
  test('服务条款渲染标题、可接受使用与回测结果免责', () => {
    render(<MemoryRouter><Terms /></MemoryRouter>);
    expect(screen.getByRole('heading', { level: 1, name: '服务条款' })).toBeInTheDocument();
    expect(screen.getByText(/可接受的使用/)).toBeInTheDocument();
    expect(screen.getByText(/不代表未来收益/)).toBeInTheDocument();
  });

  test('隐私政策渲染数据类别、导出范围与「不出售数据」', () => {
    render(<MemoryRouter><Privacy /></MemoryRouter>);
    expect(screen.getByRole('heading', { level: 1, name: '隐私政策' })).toBeInTheDocument();
    expect(screen.getByText(/只保存不可逆的哈希/)).toBeInTheDocument();
    expect(screen.getByText(/仅包含账号、安全元数据和设备信息/)).toBeInTheDocument();
  });

  test('两页都带草稿提示条，防止未填占位符就发布', () => {
    const { unmount } = render(<MemoryRouter><Terms /></MemoryRouter>);
    expect(screen.getByText(/方括号处为待填信息，发布前须经法务审核/)).toBeInTheDocument();
    unmount();
    render(<MemoryRouter><Privacy /></MemoryRouter>);
    expect(screen.getByText(/方括号处为待填信息，发布前须经法务审核/)).toBeInTheDocument();
  });
});
