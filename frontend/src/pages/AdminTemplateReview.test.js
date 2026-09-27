import React from 'react';
import { fireEvent, render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import AdminTemplateReview from './AdminTemplateReview';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    listTemplateReviews: jest.fn(),
    approveTemplate: jest.fn(),
    rejectTemplate: jest.fn()
  }
}));

describe('AdminTemplateReview', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedAdminClient.listTemplateReviews.mockResolvedValue([{
      templateId: 'tpl_1',
      templateVersionId: 'tplv_1',
      authorId: 'usr_author',
      name: '趋势模板',
      versionNo: 2,
      status: 'reviewing',
      publishFeePoints: '10',
      description: '基于均线和突破信号的策略',
      typeId: 'tpl_type_trend',
      typeName: '趋势跟踪',
      tags: ['趋势', '突破'],
      riskLevel: 'medium',
      language: 'python',
      sdkType: 'qwesdk',
      minimumSdkVersion: '2.1.0',
      clonePricePoints: '5',
      code: 'def strategy(context):\n    return []',
      parameterSchema: { window: { type: 'integer', default: 20 } }
    }]);
  });

  test('allows an administrator to inspect submitted template content before approval', async () => {
    render(<MemoryRouter><AdminTemplateReview /></MemoryRouter>);

    fireEvent.click(await screen.findByRole('button', { name: /查看内容/ }));

    expect(screen.getByText('基于均线和突破信号的策略')).toBeInTheDocument();
    expect(screen.getByText(/def strategy\(context\)/)).toBeInTheDocument();
    expect(screen.getByText('趋势跟踪')).toBeInTheDocument();
    expect(screen.getByText(/window/)).toBeInTheDocument();
  });
});
