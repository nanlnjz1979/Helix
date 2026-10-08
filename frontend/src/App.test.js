import React from 'react';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import App from './App';

jest.mock('react-redux', () => ({
  useSelector: (selector) => selector({ auth: { token: 'test-token' } })
}));

jest.mock('./components/AuthPrivateRoute', () => ({ children }) => <>{children}</>);
jest.mock('./components/AuthAdminPrivateRoute', () => ({ children }) => <>{children}</>);
jest.mock('./components/layouts/HelixWorkspaceLayout', () => ({ children }) => <>{children}</>);
jest.mock('./pages/StrategyClone', () => () => <div>策略克隆页面</div>);
jest.mock('./pages/AdminPointsManagement', () => () => <div>积分管理页面</div>);
jest.mock('./pages/SimulatorSessions', () => () => <div>模拟交易页面</div>);
jest.mock('./pages/FactorResearch', () => () => <div>因子研究工作台</div>);

function LocationProbe() {
  const { useLocation } = require('react-router-dom');
  return <output data-testid="location">{useLocation().pathname}</output>;
}

const developmentRoutes = [
  ['/batch-backtest', '批量回测'],
  ['/alpha-lab', 'Alpha 实验室'],
  ['/param-optimize', '参数优化'],
  ['/portfolio', '组合研究'],
  ['/risk', '风险监控'],
  ['/data-export', '数据导出'],
  ['/announcements', '系统公告']
];

test.each(developmentRoutes)('routes %s to the development placeholder', (path, featureName) => {
  render(<MemoryRouter initialEntries={[path]}><App /></MemoryRouter>);

  expect(screen.getByRole('heading', { name: featureName })).toBeInTheDocument();
  expect(screen.getByText('开发中')).toBeInTheDocument();
  expect(screen.queryByText('策略克隆页面')).not.toBeInTheDocument();
});

test('routes /sim to the simulator page', () => {
  render(<MemoryRouter initialEntries={['/sim']}><App /></MemoryRouter>);
  expect(screen.getByText('模拟交易页面')).toBeInTheDocument();
  expect(screen.queryByText('开发中')).not.toBeInTheDocument();
});

test('routes /factors to the factor research workspace', () => {
  render(<MemoryRouter initialEntries={['/factors']}><App /></MemoryRouter>);
  expect(screen.getByText('因子研究工作台')).toBeInTheDocument();
  expect(screen.queryByText('开发中')).not.toBeInTheDocument();
});

test.each([
  ['/admin/points-adjustments', '/admin/points/adjustments'],
  ['/admin/points-pricing', '/admin/points/pricing'],
  ['/admin/template-policy', '/admin/points/template-policy']
])('redirects legacy point route %s to %s', (legacyPath, newPath) => {
  render(<MemoryRouter initialEntries={[legacyPath]}><App /><LocationProbe /></MemoryRouter>);

  expect(screen.getByText('积分管理页面')).toBeInTheDocument();
  expect(screen.getByTestId('location')).toHaveTextContent(newPath);
});
