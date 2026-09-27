import React from 'react';
import { MemoryRouter } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import AdminTemplatePolicy from './AdminTemplatePolicy';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    getTemplatePolicy: jest.fn(),
    createTemplatePolicy: jest.fn(),
    publishTemplatePolicy: jest.fn()
  }
}));

describe('AdminTemplatePolicy', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedAdminClient.getTemplatePolicy.mockResolvedValue({ versionNo: 1, publishFeePoints: '10', clonePriceMin: '0', clonePriceMax: '1000', maxTagCount: 8, maxTagLength: 32, status: 'published' });
  });

  test('loads current policy and creates a draft through the admin API', async () => {
    typedAdminClient.createTemplatePolicy.mockResolvedValue({ versionNo: 2, status: 'draft' });
    render(<MemoryRouter><AdminTemplatePolicy /></MemoryRouter>);

    expect(await screen.findByRole('spinbutton', { name: '发布费（积分）' })).toHaveAttribute('aria-valuenow', '10');
    fireEvent.click(screen.getByRole('button', { name: /保存政策草稿/ }));
    await waitFor(() => expect(typedAdminClient.createTemplatePolicy).toHaveBeenCalled());
  });
});
