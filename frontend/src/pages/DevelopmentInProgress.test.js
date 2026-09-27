import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import '@testing-library/jest-dom';
import DevelopmentInProgress from './DevelopmentInProgress';

test('shows the requested feature as in development and returns to the workspace', async () => {
  render(
    <MemoryRouter initialEntries={['/templates']}>
      <Routes>
        <Route path="/templates" element={<DevelopmentInProgress featureName="模板库" />} />
        <Route path="/dashboard" element={<div>研究工作台</div>} />
      </Routes>
    </MemoryRouter>
  );

  expect(screen.getByRole('heading', { name: '模板库' })).toBeInTheDocument();
  expect(screen.getByText('开发中')).toBeInTheDocument();
  expect(screen.getByText('该功能正在建设中，完成后会在这里开放。')).toBeInTheDocument();

  await userEvent.click(screen.getByRole('button', { name: '返回工作台' }));
  expect(screen.getByText('研究工作台')).toBeInTheDocument();
});
