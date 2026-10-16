import { DEFAULT_ENTRY_POINT, normalizeEntryPoint } from './strategyEntryPoint';

describe('normalizeEntryPoint', () => {
  test('keeps the two current entry points unchanged', () => {
    expect(normalizeEntryPoint('qwesdk_callback_v1')).toBe('qwesdk_callback_v1');
    expect(normalizeEntryPoint('qwesdk_script')).toBe('qwesdk_script');
  });

  test('maps legacy script entry aliases onto the merged entry point', () => {
    expect(normalizeEntryPoint('qwesdk_script_v1')).toBe('qwesdk_script');
    expect(normalizeEntryPoint('qwesdk_script_v2')).toBe('qwesdk_script');
  });

  test('falls back to the default only when the strategy declares nothing', () => {
    expect(normalizeEntryPoint(undefined)).toBe(DEFAULT_ENTRY_POINT);
    expect(normalizeEntryPoint(null)).toBe(DEFAULT_ENTRY_POINT);
    expect(normalizeEntryPoint('')).toBe(DEFAULT_ENTRY_POINT);
  });

  test('preserves an unrecognized entry point instead of silently rewriting it', () => {
    // 静默退回回调式会在保存时改掉策略的入口声明；保留原值让后端去明确拒绝。
    expect(normalizeEntryPoint('qwesdk_industry_rotation_v1')).toBe('qwesdk_industry_rotation_v1');
  });
});
