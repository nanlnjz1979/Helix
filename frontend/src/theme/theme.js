export const THEME_STORAGE_KEY = 'helix-theme';
export const LIGHT_THEME = 'light';
export const DARK_THEME = 'dark';

export function normalizeTheme(value) {
  return value === DARK_THEME ? DARK_THEME : LIGHT_THEME;
}

export function readThemePreference() {
  if (typeof window === 'undefined') return LIGHT_THEME;
  try {
    return normalizeTheme(window.localStorage.getItem(THEME_STORAGE_KEY));
  } catch (error) {
    return LIGHT_THEME;
  }
}

export function applyThemePreference(value = readThemePreference()) {
  const theme = normalizeTheme(value);
  if (typeof document !== 'undefined') {
    document.documentElement.dataset.helixTheme = theme;
    document.documentElement.style.colorScheme = theme;
  }
  return theme;
}

export function setThemePreference(value) {
  const theme = normalizeTheme(value);
  if (typeof window !== 'undefined') {
    window.localStorage.setItem(THEME_STORAGE_KEY, theme);
    applyThemePreference(theme);
    window.dispatchEvent(new CustomEvent('helix-theme-change', { detail: theme }));
  }
  return theme;
}
