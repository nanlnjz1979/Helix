import React from 'react';
import { MemoryRouter } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import TemplateSubmit from './TemplateSubmit';
import { typedMyTemplateClient, typedStrategyClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedMyTemplateClient: {
    listTypes: jest.fn(),
    create: jest.fn()
  },
  typedStrategyClient: {
    get: jest.fn()
  }
}));

describe('TemplateSubmit', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedMyTemplateClient.listTypes.mockResolvedValue([{ id: 'type_trend', code: 'trend', name: '趋势跟踪' }]);
    typedMyTemplateClient.create.mockResolvedValue({ templateId: 'tpl_1', templateVersionId: 'tv_1' });
  });

  test('renders new-version mode when opened from a rejected template', async () => {
    render(
      <MemoryRouter initialEntries={['/my-templates/new?templateId=tpl_1&name=%E8%B6%8B%E5%8A%BF%E6%A8%A1%E6%9D%BF']}>
        <TemplateSubmit />
      </MemoryRouter>
    );

    expect(await screen.findByText('创建模板新版本')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /提交新版本并冻结发布费/ })).toBeInTheDocument();
    expect(screen.getByDisplayValue('趋势模板')).toBeInTheDocument();
  });

  test('prefills the submission form from a strategy', async () => {
    typedStrategyClient.get.mockResolvedValue({
      id: 'st_1',
      name: '均线策略',
      description: '根据均线交叉交易',
      strategyType: 'trend',
      code: 'class MovingAverageStrategy:\n    pass',
      parameters: { shortWindow: 5, longWindow: 20 }
    });

    render(
      <MemoryRouter initialEntries={['/my-templates/new?strategyId=st_1']}>
        <TemplateSubmit />
      </MemoryRouter>
    );

    expect(await screen.findByText('已从策略“均线策略”带入内容，可继续修改后提交审核')).toBeInTheDocument();
    expect(typedStrategyClient.get).toHaveBeenCalledWith('st_1');
    await waitFor(() => expect(screen.getByDisplayValue('均线策略')).toBeInTheDocument());
    expect(screen.getByDisplayValue('根据均线交叉交易')).toBeInTheDocument();
    expect(screen.getByPlaceholderText('请输入可公开发布的策略代码')).toHaveValue('class MovingAverageStrategy:\n    pass');
    expect(screen.getByText('趋势跟踪')).toBeInTheDocument();
  });

  test('shows a visible error when the source strategy cannot be loaded', async () => {
    typedStrategyClient.get.mockRejectedValue(new Error('Strategy detail request failed (404): not found'));

    render(
      <MemoryRouter initialEntries={['/my-templates/new?strategyId=missing']}>
        <TemplateSubmit />
      </MemoryRouter>
    );

    expect(await screen.findByText('策略内容加载失败')).toBeInTheDocument();
    expect(screen.getByText(/404/)).toBeInTheDocument();
  });

  test('keeps the source strategy parameters when saving a draft', async () => {
    typedStrategyClient.get.mockResolvedValue({
      id: 'st_1',
      name: '均线策略',
      strategyType: 'trend',
      code: 'pass',
      parameters: { shortWindow: 5, longWindow: 20 }
    });

    render(
      <MemoryRouter initialEntries={['/my-templates/new?strategyId=st_1']}>
        <TemplateSubmit />
      </MemoryRouter>
    );

    await waitFor(() => expect(screen.getByDisplayValue('均线策略')).toBeInTheDocument());
    fireEvent.click(screen.getByRole('button', { name: /保存草稿/ }));

    await waitFor(() => expect(typedMyTemplateClient.create).toHaveBeenCalledWith(expect.objectContaining({
      parameterSchema: { shortWindow: 5, longWindow: 20 }
    })));
  });
});
