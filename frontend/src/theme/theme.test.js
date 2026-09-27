import { applyThemePreference, normalizeTheme, readThemePreference, setThemePreference } from './theme';

test('normalizes and persists the supported theme choices', () => {
  expect(normalizeTheme('unknown')).toBe('light');
  expect(readThemePreference()).toBe('light');
  setThemePreference('dark');
  expect(readThemePreference()).toBe('dark');
  applyThemePreference('light');
  expect(document.documentElement.dataset.helixTheme).toBe('light');
});
