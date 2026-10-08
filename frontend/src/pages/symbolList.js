const SYMBOL_PATTERN = /^\d{6}\.(SZ|SH)$/;
export const MAX_SYMBOLS = 200;

export function normalizeSymbolList(raw) {
  const items = Array.isArray(raw) ? raw : String(raw || '').split(/[\s,，]+/);
  const symbols = [];
  const seen = new Set();
  for (const item of items) {
    const code = String(item || '').trim().toUpperCase();
    if (!code) continue;
    if (!SYMBOL_PATTERN.test(code)) {
      throw new Error(`标的格式无效：${code}，应为 000001.SZ 或 600000.SH`);
    }
    if (seen.has(code)) continue;
    seen.add(code);
    symbols.push(code);
  }
  if (symbols.length === 0) throw new Error('请至少填写一只标的');
  if (symbols.length > MAX_SYMBOLS) throw new Error('标的最多 200 只');
  return symbols;
}
