import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import StrategyEdit from './StrategyEdit';
import { typedStrategyClient, typedStrategyCategoryClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedStrategyClient: {
    get: jest.fn(),
    update: jest.fn(),
    compileDraft: jest.fn()
  },
  typedStrategyCategoryClient: {
    list: jest.fn()
  }
}));

jest.mock('@monaco-editor/react', () => ({
  __esModule: true,
  default: ({ value, onChange }) => (
    <textarea
      aria-label="策略代码"
      value={value}
      onChange={(event) => onChange(event.target.value)}
    />
  )
}));

const strategyCode = 'class StrategyParams:\n    def __init__(self):\n        self.lookback = 20 # 回看周期';

const renderStrategyEdit = () => render(
  <MemoryRouter initialEntries={['/strategy/edit/st_1']}>
    <Routes>
      <Route path="/strategy/edit/:id" element={<StrategyEdit />} />
    </Routes>
  </MemoryRouter>
);

describe('StrategyEdit workbench', () => {
  beforeEach(() => {
    typedStrategyClient.get.mockReset().mockResolvedValue({
      id: 'st_1',
      name: '均线策略',
      description: '趋势跟随策略',
      strategyType: '技术指标',
      status: 'active',
      code: strategyCode,
      parameters: { lookback: 20 }
    });
    typedStrategyClient.update.mockReset().mockResolvedValue(undefined);
    typedStrategyCategoryClient.list.mockReset().mockResolvedValue({ items: [], tags: [] });
    typedStrategyClient.compileDraft.mockReset().mockResolvedValue({
      status: 'success',
      message: '编译成功',
      codeHash: 'sha256:abc',
      entryPoint: 'qwesdk_callback_v1',
      symbols: ['initialize']
    });
  });

  test('shows code and compile controls together, and renders the compile result', async () => {
    renderStrategyEdit();

    const editor = await screen.findByRole('textbox', { name: '策略代码' });
    expect(editor).toHaveValue(strategyCode);
    expect(screen.getByRole('navigation', { name: '策略编辑' })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /基本信息/ }));
    expect(screen.getByRole('textbox', { name: '策略名称' })).toHaveValue('均线策略');
    fireEvent.click(screen.getByRole('button', { name: /代码/ }));

    fireEvent.click(screen.getByRole('button', { name: '编译代码' }));

    await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('编译成功'));
    fireEvent.click(screen.getByRole('tab', { name: '产物' }));
    expect(screen.getByText(/sha256:abc/)).toBeInTheDocument();
    expect(typedStrategyClient.compileDraft).toHaveBeenCalledWith(
      { code: strategyCode, entryPoint: 'qwesdk_callback_v1' },
      expect.anything()
    );
  });

  test('normalizes a legacy script entry point before compiling', async () => {
    typedStrategyClient.get.mockResolvedValue({
      id: 'st_1',
      name: '因子组合策略',
      description: '由因子组合回测生成',
      strategyType: 'technical',
      status: 'draft',
      code: 'import m\\nFACTOR_STRATEGY = {}\\ndef main(runtime):\\n    return m.factor_strategy.v1(runtime, FACTOR_STRATEGY)',
      // 存量策略存的是历史脚本入口值，编译时必须归一成唯一的脚本入口。
      parameters: { strategyEntryPoint: 'qwesdk_script_v1' }
    });
    renderStrategyEdit();

    await screen.findByRole('textbox', { name: '策略代码' });
    fireEvent.click(screen.getByRole('button', { name: '编译代码' }));

    await waitFor(() => expect(typedStrategyClient.compileDraft).toHaveBeenCalledWith(
      expect.objectContaining({ entryPoint: 'qwesdk_script' }),
      expect.anything()
    ));
  });

  test('keeps output tabs keyboard-accessible and connected to their panel', async () => {
    renderStrategyEdit();

    await screen.findByRole('textbox', { name: '策略代码' });
    const logsTab = screen.getByRole('tab', { name: '日志' });
    const panel = screen.getByRole('tabpanel');

    expect(logsTab).toHaveAttribute('aria-controls', panel.id);
    expect(panel).toHaveAttribute('aria-labelledby', logsTab.id);

    fireEvent.keyDown(logsTab, { key: 'ArrowRight' });
    expect(screen.getByRole('tab', { name: '产物' })).toHaveAttribute('aria-selected', 'true');
    expect(document.activeElement).toBe(screen.getByRole('tab', { name: '产物' }));
  });

  test('shows a stopped status when compilation is cancelled', async () => {
    typedStrategyClient.compileDraft.mockReturnValue(new Promise(() => {}));
    renderStrategyEdit();

    await screen.findByRole('textbox', { name: '策略代码' });
    fireEvent.click(screen.getByRole('button', { name: '编译代码' }));
    expect(screen.getByRole('status')).toHaveTextContent('编译中');

    fireEvent.click(screen.getByRole('button', { name: /停止/ }));
    expect(screen.getByRole('status')).toHaveTextContent('已停止');
  });

  test('persists edited parsed parameters with the strategy', async () => {
    renderStrategyEdit();

    await screen.findByRole('textbox', { name: '策略代码' });
    fireEvent.click(screen.getByRole('button', { name: /参数/ }));
    fireEvent.change(screen.getByRole('spinbutton'), { target: { value: '30' } });
    fireEvent.click(screen.getByRole('button', { name: /保存修改/ }));

    await waitFor(() => expect(typedStrategyClient.update).toHaveBeenCalledWith('st_1', expect.objectContaining({
      parameters: expect.objectContaining({ lookback: 30 })
    })));
  });
});
