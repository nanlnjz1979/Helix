import React from 'react';
import '@testing-library/jest-dom';
import { fireEvent, render, screen } from '@testing-library/react';
import { Provider } from 'react-redux';
import store from '../store';
import Profile from './Profile';

beforeEach(() => {
  localStorage.clear();
  store.dispatch({ type: 'LOAD_USER_SUCCESS', payload: { id: 'usr_1', email: 'researcher@example.com', username: '研究员A', role: 'user' } });
});

test('offers a user-editable interface theme preference', () => {
  render(<Provider store={store}><Profile /></Provider>);
  expect(screen.getByText('界面偏好')).toBeInTheDocument();
  const themeSelect = screen.getByRole('combobox', { name: '界面主题' });
  fireEvent.mouseDown(themeSelect);
  fireEvent.click(screen.getByText('深色（研究终端）'));
  expect(localStorage.getItem('helix-theme')).toBe('dark');
  expect(document.documentElement.dataset.helixTheme).toBe('dark');
});
