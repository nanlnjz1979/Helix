import { useEffect, useState } from 'react';
import { applyThemePreference, readThemePreference, setThemePreference } from './theme';

export default function useThemePreference() {
  const [theme, setTheme] = useState(readThemePreference);

  useEffect(() => {
    applyThemePreference(theme);
    const handleThemeChange = (event) => setTheme(event.detail || readThemePreference());
    window.addEventListener('helix-theme-change', handleThemeChange);
    return () => window.removeEventListener('helix-theme-change', handleThemeChange);
  }, [theme]);

  return {
    theme,
    setTheme: (nextTheme) => {
      const next = setThemePreference(nextTheme);
      setTheme(next);
      return next;
    }
  };
}
