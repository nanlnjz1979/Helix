import React from 'react';
import { render, act } from '@testing-library/react';
import '@testing-library/jest-dom';
import { Provider } from 'react-redux';
import { createStore } from 'redux';
import { MemoryRouter, Routes, Route, useLocation } from 'react-router-dom';
import LoginModal from './LoginModal';
import rootReducer from '../../store/reducers';

beforeEach(() => jest.useFakeTimers());
afterEach(() => jest.useRealTimers());

function LocationProbe() {
  const location = useLocation();
  return <output data-testid="location">{location.pathname}</output>;
}

test('hidden login modal does not redirect a restored session', () => {
  const store = createStore(rootReducer);
  store.dispatch({
    type: 'LOGIN_SUCCESS',
    payload: { user: { id: 'usr_restored', email: 'restored@example.com' }, token: 'access-token' }
  });

  const { getByTestId } = render(
    <Provider store={store}>
      <MemoryRouter initialEntries={['/backtests/bt_1/result']}>
        <LoginModal visible={false} onCancel={jest.fn()} />
        <Routes>
          <Route path="*" element={<LocationProbe />} />
        </Routes>
      </MemoryRouter>
    </Provider>
  );

  act(() => {
    jest.advanceTimersByTime(150);
  });

  expect(getByTestId('location')).toHaveTextContent('/backtests/bt_1/result');
});
