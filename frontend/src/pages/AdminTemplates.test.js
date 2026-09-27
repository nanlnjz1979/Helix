import React from 'react';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import AdminTemplates from './AdminTemplates';
import { typedTemplateClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedTemplateClient: {
    list: jest.fn()
  }
}));

jest.mock('../services/categoryAPI', () => ({
  __esModule: true,
  default: {
    getCategoryTree: jest.fn(() => Promise.reject(new Error('旧分类接口不应被调用')))
  }
}));

describe('AdminTemplates', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedTemplateClient.list.mockResolvedValue({
      items: [{
        id: 'tpl_1',
        name: '趋势模板',
        version: '2',
        status: 'published',
        riskLevel: 'medium',
        language: 'python',
        sdkType: 'qwesdk'
      }],
      page: { nextCursor: null, hasNext: false, pageSize: 50, returned: 1 }
    });
  });

  test('loads templates through the current Java template catalog without clearing the admin session', async () => {
    render(<MemoryRouter><AdminTemplates /></MemoryRouter>);

    expect(await screen.findByText('趋势模板')).toBeInTheDocument();
    expect(typedTemplateClient.list).toHaveBeenCalledWith({ pageSize: 50 });
  });
});
