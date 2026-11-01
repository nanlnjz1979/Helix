import {
  EMPTY,
  directionTone,
  formatAmount,
  formatCompactAmount,
  formatInteger,
  formatPercent,
  formatRatio,
  formatSignedAmount
} from './format';

describe('format helpers', () => {
  describe('formatAmount', () => {
    it('adds thousands separators and keeps two decimals', () => {
      expect(formatAmount(10156341.45)).toBe('10,156,341.45');
      expect(formatAmount(0)).toBe('0.00');
    });

    it('returns the placeholder for values that cannot be computed', () => {
      expect(formatAmount(null)).toBe(EMPTY);
      expect(formatAmount(undefined)).toBe(EMPTY);
      expect(formatAmount('')).toBe(EMPTY);
      expect(formatAmount('not a number')).toBe(EMPTY);
      expect(formatAmount(NaN)).toBe(EMPTY);
      expect(formatAmount(Infinity)).toBe(EMPTY);
    });
  });

  describe('formatCompactAmount', () => {
    it('switches to 万 and 亿 for large values', () => {
      expect(formatCompactAmount(11079000)).toBe('1107.9 万');
      expect(formatCompactAmount(250000000)).toBe('2.50 亿');
    });

    it('falls back to the plain amount below the threshold', () => {
      expect(formatCompactAmount(9999)).toBe('9,999.00');
    });

    it('returns the placeholder for unusable values', () => {
      expect(formatCompactAmount(null)).toBe(EMPTY);
    });
  });

  describe('formatPercent', () => {
    it('treats the input as a ratio', () => {
      expect(formatPercent(0.0156)).toBe('1.56%');
      expect(formatPercent(-0.0042)).toBe('-0.42%');
    });

    it('adds an explicit sign on request', () => {
      expect(formatPercent(0.0156, { sign: true })).toBe('+1.56%');
      expect(formatPercent(-0.0042, { sign: true })).toBe('-0.42%');
    });

    it('keeps zero as a real value rather than the placeholder', () => {
      expect(formatPercent(0)).toBe('0.00%');
    });

    it('returns the placeholder for unusable values', () => {
      expect(formatPercent(null)).toBe(EMPTY);
    });
  });

  describe('formatInteger', () => {
    it('does not pad decimals', () => {
      expect(formatInteger(208)).toBe('208');
      expect(formatInteger(12345)).toBe('12,345');
    });

    it('returns the placeholder for unusable values', () => {
      expect(formatInteger(null)).toBe(EMPTY);
    });
  });

  describe('formatRatio', () => {
    it('keeps the raw precision', () => {
      expect(formatRatio(0.094)).toBe('0.0940');
      expect(formatRatio(0.094, 3)).toBe('0.094');
    });
  });

  describe('formatSignedAmount', () => {
    it('prefixes positive values with a plus sign', () => {
      expect(formatSignedAmount(156341.45)).toBe('+156,341.45');
      expect(formatSignedAmount(-480.74)).toBe('-480.74');
    });
  });

  describe('directionTone', () => {
    it('maps the sign to the direction class', () => {
      expect(directionTone(1)).toBe('is-up');
      expect(directionTone(-1)).toBe('is-down');
    });

    it('returns an empty class for zero and unusable values', () => {
      expect(directionTone(0)).toBe('');
      expect(directionTone(null)).toBe('');
    });
  });
});
