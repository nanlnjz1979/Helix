import React from 'react';
import { MemoryRouter } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import AdminTemplateTypes from './AdminTemplateTypes';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    listTemplateTypes: jest.fn(),
    createTemplateType: jest.fn()
  }
}));

describe('AdminTemplateTypes', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedAdminClient.listTemplateTypes.mockResolvedValue([{ id: 'type_trend', code: 'trend', name: '趋势跟踪', status: 'active', sortOrder: 10 }]);
  });

  test('lists types and creates a type through the admin API', async () => {
    typedAdminClient.createTemplateType.mockResolvedValue({ id: 'type_factor', code: 'factor', name: '多因子', status: 'active', sortOrder: 20 });
    render(<MemoryRouter><AdminTemplateTypes /></MemoryRouter>);

    expect(await screen.findByText('趋势跟踪')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /新增模板类型/ }));
    fireEvent.change(screen.getByRole('textbox', { name: '编码' }), { target: { value: 'factor' } });
    fireEvent.change(screen.getByRole('textbox', { name: '名称' }), { target: { value: '多因子' } });
    fireEvent.click(screen.getByRole('button', { name: /保存模板类型/ }));
    await waitFor(() => expect(typedAdminClient.createTemplateType).toHaveBeenCalledWith(expect.objectContaining({ code: 'factor', name: '多因子' })));
  });
});
