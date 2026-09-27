const TARGET_KEYS = new Set(['role', 'name', 'label', 'text', 'testId']);

export function validateTarget(target = {}) {
  if (!target || typeof target !== 'object' || Array.isArray(target)) throw new Error('定位器必须是对象');
  const keys = Object.keys(target);
  if (!keys.length || keys.some((key) => !TARGET_KEYS.has(key))) throw new Error('定位器只允许 role/name/label/text/testId');
  if (target.role && !target.name && keys.length > 1) throw new Error('role 定位器只能额外包含 name');
  const primary = ['role', 'label', 'text', 'testId'].filter((key) => target[key] !== undefined);
  if (primary.length !== 1) throw new Error('定位器必须且只能指定一种主定位方式');
  for (const value of Object.values(target)) {
    if (typeof value !== 'string' || !value.trim()) throw new Error('定位器值必须是非空字符串');
  }
  return target;
}

export function resolveTarget(page, target = {}) {
  const value = validateTarget(target);
  if (value.role) return page.getByRole(value.role, value.name ? { name: value.name, exact: true } : undefined);
  if (value.label) return page.getByLabel(value.label, { exact: true });
  if (value.text) return page.getByText(value.text, { exact: true });
  return page.getByTestId(value.testId);
}

export const SUPPORTED_TARGET_KEYS = Object.freeze([...TARGET_KEYS]);
