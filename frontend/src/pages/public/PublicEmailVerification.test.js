import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import PublicEmailVerification from './PublicEmailVerification';
import { typedAuthClient } from '../../services/typedHelixApi';

jest.mock('../../services/typedHelixApi', () => ({
  typedAuthClient: { verifyEmail: jest.fn() }
}));

beforeEach(() => {
  typedAuthClient.verifyEmail.mockReset();
  window.history.replaceState({}, '', '/verify-email?token=verify-token');
});

test('verifies the email token and never stores it in local storage', async () => {
  typedAuthClient.verifyEmail.mockResolvedValue(undefined);

  render(<MemoryRouter><PublicEmailVerification /></MemoryRouter>);

  await waitFor(() => expect(typedAuthClient.verifyEmail).toHaveBeenCalledWith('verify-token'));
  expect(await screen.findByText('邮箱验证成功')).toBeInTheDocument();
  expect(window.location.search).toBe('');
  expect(localStorage.length).toBe(0);
});
