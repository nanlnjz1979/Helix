import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import AdminCategoryPolicyPublish from './AdminCategoryPolicyPublish';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: { publishCategoryPolicy: jest.fn() }
}));

jest.setTimeout(15000);

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/admin/categories/cat_research/publish']}>
      <Routes><Route path="/admin/categories/:categoryId/publish" element={<AdminCategoryPolicyPublish />} /></Routes>
    </MemoryRouter>
  );
}

test('publishes a policy version and shows the publication result', async () => {
  typedAdminClient.publishCategoryPolicy.mockResolvedValue({
    id: 'pub_1', categoryId: 'cat_research', policyVersionId: 'pol_v2', categoryStatus: 'active', replayed: false
  });
  renderPage();

  await userEvent.type(screen.getByLabelText('策略版本'), 'pol_v2');
  await userEvent.type(screen.getByLabelText('发布理由'), '升级权益');
  await userEvent.click(screen.getByRole('button', { name: /发布策略/ }));

  expect(await screen.findByText('策略发布成功')).toBeInTheDocument();
  expect(screen.getByText(/pol_v2/)).toBeInTheDocument();
  expect(typedAdminClient.publishCategoryPolicy).toHaveBeenCalledWith(
    'cat_research', { policyVersionId: 'pol_v2', reason: '升级权益' }, expect.any(String)
  );
});

test('shows permission and validation errors', async () => {
  typedAdminClient.publishCategoryPolicy.mockRejectedValueOnce({ response: { status: 403 } })
    .mockRejectedValueOnce({ response: { status: 422, data: { message: '策略版本不属于当前人员类别' } } });
  renderPage();

  await userEvent.type(screen.getByLabelText('策略版本'), 'pol_v2');
  await userEvent.type(screen.getByLabelText('发布理由'), '升级权益');
  await userEvent.click(screen.getByRole('button', { name: /发布策略/ }));
  expect(await screen.findByText('没有类别策略发布权限')).toBeInTheDocument();

  await userEvent.click(screen.getByRole('button', { name: /重新提交/ }));
  expect(await screen.findByText('策略版本不属于当前人员类别')).toBeInTheDocument();
  expect(typedAdminClient.publishCategoryPolicy.mock.calls[1][2])
    .toBe(typedAdminClient.publishCategoryPolicy.mock.calls[0][2]);
});
