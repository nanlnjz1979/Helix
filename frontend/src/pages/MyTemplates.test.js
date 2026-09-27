import React from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { fireEvent, render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import MyTemplates from './MyTemplates';
import { typedMyTemplateClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedMyTemplateClient: {
    list: jest.fn()
  }
}));

const LocationProbe = () => {
  const location = useLocation();
  return <output data-testid="location">{location.pathname}{location.search}</output>;
};

describe('MyTemplates', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedMyTemplateClient.list.mockResolvedValue([
      { templateId: 'tpl_1', templateVersionId: 'tplv_1', name: '趋势模板', versionNo: 1, status: 'rejected',
        publishFeePoints: '10', clonePricePoints: '5', tags: ['trend'], rejectionReason: '请补充风险说明' }
    ]);
  });

  test('offers a new version action for a rejected template', async () => {
    render(
      <MemoryRouter initialEntries={['/my-templates']}>
        <Routes>
          <Route path="*" element={<><MyTemplates /><LocationProbe /></>} />
        </Routes>
      </MemoryRouter>
    );

    expect(await screen.findByText('请补充风险说明')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '创建新版本' }));
    expect(screen.getByTestId('location')).toHaveTextContent('/my-templates/new?templateId=tpl_1');
  });
});
