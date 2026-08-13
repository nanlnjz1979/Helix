import React from 'react';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import HelixWorkspaceLayout from './HelixWorkspaceLayout';

test('renders the Figma workspace navigation and account summary', () => {
  render(
    <MemoryRouter initialEntries={['/dashboard']}>
      <HelixWorkspaceLayout>
        <div>页面内容</div>
      </HelixWorkspaceLayout>
    </MemoryRouter>
  );

  expect(screen.getAllByText('Helix 量化')).toHaveLength(2);
  expect(screen.getByText('研究工作台')).toBeInTheDocument();
  expect(screen.getByText('积分与权益')).toBeInTheDocument();
  expect(screen.getByText('252')).toBeInTheDocument();
  expect(screen.getByText('页面内容')).toBeInTheDocument();
});
