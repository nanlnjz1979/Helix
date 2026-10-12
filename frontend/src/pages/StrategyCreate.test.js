import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import StrategyCreate from './StrategyCreate';
import { typedStrategyClient, typedStrategyCategoryClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedStrategyClient: { create: jest.fn(), compileDraft: jest.fn() },
  typedStrategyCategoryClient: { list: jest.fn() }
}));

jest.mock('@monaco-editor/react', () => ({
  __esModule: true,
  default: ({ value, onChange }) => (
    <textarea aria-label="策略代码" value={value} onChange={(event) => onChange(event.target.value)} />
  )
}));

const renderCreate = () => render(<MemoryRouter><StrategyCreate /></MemoryRouter>);

describe('StrategyCreate（与编辑共用 StrategyEditor）', () => {
  beforeEach(() => {
    typedStrategyClient.create.mockReset().mockResolvedValue({ id: 'st_new' });
    typedStrategyClient.compileDraft.mockReset().mockResolvedValue({
      status: 'success', message: '编译成功', codeHash: 'sha256:abc', entryPoint: 'qwesdk_callback_v1', symbols: []
    });
    typedStrategyCategoryClient.list.mockReset().mockResolvedValue({ items: [], tags: [] });
  });

  test('新建模式用创建文案，并带真实代码编辑器（不再是假占位）', () => {
    renderCreate();
    expect(screen.getByRole('heading', { name: '创建新策略' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /保存策略/ })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /代码/ }));
    expect(screen.getByRole('textbox', { name: '策略代码' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '编译代码' })).toBeInTheDocument();
  });

  test('新建时也能编译草稿（走不带 id 的 compileDraft）', async () => {
    renderCreate();
    fireEvent.click(screen.getByRole('button', { name: /代码/ }));
    fireEvent.click(screen.getByRole('button', { name: '编译代码' }));

    await waitFor(() => expect(typedStrategyClient.compileDraft).toHaveBeenCalled());
    await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('编译成功'));
  });

  test('保存走 create，并把入口契约写进 parameters', async () => {
    renderCreate();
    fireEvent.change(screen.getByRole('textbox', { name: '策略名称' }), { target: { value: '新策略' } });
    fireEvent.change(screen.getByRole('textbox', { name: '策略描述' }), { target: { value: '描述' } });
    fireEvent.click(screen.getByRole('button', { name: /代码/ }));
    fireEvent.change(screen.getByRole('textbox', { name: '策略代码' }), {
      target: { value: 'def initialize(context):\n    pass\n' }
    });
    fireEvent.click(screen.getByRole('button', { name: /保存策略/ }));

    await waitFor(() => expect(typedStrategyClient.create).toHaveBeenCalledWith(expect.objectContaining({
      name: '新策略',
      parameters: expect.objectContaining({ strategyEntryPoint: 'qwesdk_callback_v1' })
    })));
  });
});
