/** 背离扫描派生模型（buildDivergenceModel）的单元测试。 */
import {
  DIVERGENCE_KEY_SIGNALS,
  DIVERGENCE_SIGNAL_ORDER,
  DIVERGENCE_SIGNALS,
  buildDivergenceModel,
  divergenceSortComparator,
  phaseToSignal
} from './SwCongestion';

/** 构造周期接口条目：phaseSeries 是 [下标, 相位] 稀疏序列。 */
function item(name, phases, extra = {}) {
  const phaseSeries = phases.map((phase, index) => [index, phase]);
  return {
    name,
    indexCode: '801010',
    phase: phases[phases.length - 1] || '未知',
    congestion: extra.congestion ?? 50,
    return5: extra.return5 ?? null,
    return20: extra.return20 ?? null,
    congestionSeries: phases.map((_, index) => [index, extra.congestion ?? 50]),
    phaseSeries,
    ...extra.overrides
  };
}

describe('phaseToSignal', () => {
  test('六个相位一一映射到信号，未知归 unknown', () => {
    expect(phaseToSignal('预热')).toBe('potential');
    expect(phaseToSignal('启动')).toBe('trend');
    expect(phaseToSignal('主升')).toBe('caution');
    expect(phaseToSignal('降温')).toBe('cooling');
    expect(phaseToSignal('退潮')).toBe('risk');
    expect(phaseToSignal('冰点')).toBe('cold');
    expect(phaseToSignal('未知')).toBe('unknown');
    expect(phaseToSignal(null)).toBe('unknown');
    expect(phaseToSignal('不存在的相位')).toBe('unknown');
  });
});

describe('buildDivergenceModel', () => {
  test('信号翻译：phaseSeries 逐日映射，计数守恒', () => {
    const items = [
      item('A', ['预热', '预热', '启动'], { congestion: 30, return20: 5 }),
      item('B', ['退潮', '退潮', '退潮'], { congestion: 82, return20: -4 }),
      item('C', ['未知', '未知', '未知'])
    ];
    const model = buildDivergenceModel(items, 3);

    expect(model.rows).toHaveLength(3);
    // 计数守恒：各信号数量之和等于行业总数。
    const total = DIVERGENCE_SIGNAL_ORDER.reduce(
      (sum, key) => sum + model.counts[key], 0);
    expect(total).toBe(3);

    expect(model.rows[0].signals[0].signal).toBe('potential');
    expect(model.rows[0].signals[2].signal).toBe('trend');
    expect(model.rows[1].signal).toBe('risk');
    expect(model.rows[2].signal).toBe('unknown');

    expect(model.counts.potential + model.counts.trend).toBe(1);
    expect(model.counts.risk).toBe(1);
    expect(model.counts.unknown).toBe(1);
  });

  test('持续天数：末尾连续相同相位；截断窗口加 + 标记', () => {
    const items = [
      item('A', ['预热', '预热', '预热']),      // 全窗口同状态 → 3 且截断
      item('B', ['退潮', '预热', '预热']),      // 末尾 2 天
      item('C', ['主升', '退潮', '主升'])       // 末尾 1 天
    ];
    const model = buildDivergenceModel(items, 3);
    expect(model.rows[0].stateDays).toBe(3);
    expect(model.rows[0].stateDaysTruncated).toBe(true);
    expect(model.rows[1].stateDays).toBe(2);
    expect(model.rows[1].stateDaysTruncated).toBe(false);
    expect(model.rows[2].stateDays).toBe(1);
  });

  test('isNew：今日相位与上一交易日不同时为 true', () => {
    const items = [
      item('A', ['预热', '预热', '启动']),
      item('B', ['退潮', '退潮', '退潮'])
    ];
    const model = buildDivergenceModel(items, 3);
    expect(model.rows[0].isNew).toBe(true);
    expect(model.rows[1].isNew).toBe(false);
  });

  test('5 日变化：与 5 个交易日前相比', () => {
    // 12 天窗口：前 6 天退潮、后 6 天预热 → 当日 potential 1 / risk 0；
    // 「5 日前」（末尾倒数第 6 个，即下标 6）已是预热 → previousCounts.potential 1。
    // deltas.risk = 0 - 0 = 0（5 日前退潮已结束）；potential 持平。
    const phases = [
      ...Array(6).fill('退潮'),
      ...Array(6).fill('预热')
    ];
    const model = buildDivergenceModel([item('A', phases)], 12);
    expect(model.counts.risk).toBe(0);
    expect(model.counts.potential).toBe(1);
    expect(model.previousCounts.potential).toBe(1);
    expect(model.previousCounts.risk).toBe(0);
    expect(model.deltas.potential).toBe(0);
    expect(model.deltas.risk).toBe(0);
  });

  test('2×3 矩阵：按 R20 符号与拥挤档分组', () => {
    const items = [
      item('上行低', Array(3).fill('预热'), { congestion: 30, return20: 5 }),
      item('上行中', Array(3).fill('启动'), { congestion: 50, return20: 3 }),
      item('上行高', Array(3).fill('主升'), { congestion: 85, return20: 8 }),
      item('下行高', Array(3).fill('退潮'), { congestion: 80, return20: -6 }),
      item('下行中', Array(3).fill('降温'), { congestion: 45, return20: -2 }),
      item('下行低', Array(3).fill('冰点'), { congestion: 20, return20: -1 })
    ];
    const model = buildDivergenceModel(items, 3);
    expect(model.matrix.up.low).toHaveLength(1);
    expect(model.matrix.up.mid).toHaveLength(1);
    expect(model.matrix.up.high).toHaveLength(1);
    expect(model.matrix.down.low).toHaveLength(1);
    expect(model.matrix.down.mid).toHaveLength(1);
    expect(model.matrix.down.high).toHaveLength(1);
    expect(model.matrix.up.high[0].name).toBe('上行高');
  });

  test('极热：主升且拥挤度 ≥90 时最新格做强调，不新增状态', () => {
    const items = [item('A', ['启动', '主升', '主升'], { congestion: 93, return20: 8 })];
    const model = buildDivergenceModel(items, 3);
    const row = model.rows[0];
    expect(row.signal).toBe('caution');
    expect(row.signals[2].extreme).toBe(true);
    expect(row.signals[1].extreme).toBe(false);
    // 矩阵仍归入 up.high，不拆分。
    expect(model.matrix.up.high).toHaveLength(1);
  });

  test('R20 缺失的行业不进矩阵，但保留在行集里', () => {
    const items = [item('A', ['预热'], { congestion: 30, return20: null })];
    const model = buildDivergenceModel(items, 1);
    expect(model.rows).toHaveLength(1);
    expect(model.matrix.up.low).toHaveLength(0);
    expect(model.matrix.down.low).toHaveLength(0);
  });

  test('空输入返回空模型且各信号计数为 0', () => {
    const model = buildDivergenceModel([], 0);
    expect(model.rows).toHaveLength(0);
    DIVERGENCE_SIGNAL_ORDER.forEach((key) => {
      expect(model.counts[key]).toBe(0);
    });
  });
});

describe('multi-select filter semantics', () => {
  // 直接验证筛选语义：toggle 集合的并集行为。
  // （React 状态交互在集成测试里覆盖，这里锁纯逻辑。）
  function applyFilter(rows, filters) {
    return filters.size
      ? rows.filter((row) => filters.has(row.signal))
      : rows;
  }

  const rows = [
    { name: 'A', signal: 'potential' },
    { name: 'B', signal: 'caution' },
    { name: 'C', signal: 'risk' },
    { name: 'D', signal: 'potential' }
  ];

  test('空集合等于不筛选', () => {
    expect(applyFilter(rows, new Set())).toHaveLength(4);
  });

  test('单选等价于该信号的全部行业', () => {
    expect(applyFilter(rows, new Set(['potential']))).toHaveLength(2);
  });

  test('多选取并集：潜力+风险 = 3 行', () => {
    expect(applyFilter(rows, new Set(['potential', 'risk']))).toHaveLength(3);
  });

  test('toggle 再点一次移出集合', () => {
    const filters = new Set(['potential', 'risk']);
    filters.delete('potential');
    expect(applyFilter(rows, filters)).toHaveLength(1);
  });
});

describe('divergenceSortComparator', () => {
  const rows = (list) => list.map(([name, signal, congestion]) => ({
    name, signal, congestion, return20: 1
  }));

  test('风险优先：风险 → 警惕 → 潜力 → 顺势 → 降温 → 冰点 → 未知', () => {
    const sorted = rows([
      ['甲', 'potential', 30],
      ['乙', 'unknown', 50],
      ['丙', 'risk', 60],
      ['丁', 'caution', 90],
      ['戊', 'cold', 20]
    ]).sort(divergenceSortComparator('risk'));
    expect(sorted.map((row) => row.name)).toEqual(['丙', '丁', '甲', '戊', '乙']);
  });

  test('同组内：风险/警惕按拥挤度降序，潜力按拥挤度升序', () => {
    const sorted = rows([
      ['低拥挤潜力', 'potential', 25],
      ['高拥挤潜力', 'potential', 38],
      ['低拥挤警惕', 'caution', 76],
      ['高拥挤警惕', 'caution', 92]
    ]).sort(divergenceSortComparator('risk'));
    expect(sorted.map((row) => row.name)).toEqual(
      ['高拥挤警惕', '低拥挤警惕', '低拥挤潜力', '高拥挤潜力']);
  });

  test('关键信号集合是 潜力/警惕/风险', () => {
    expect(DIVERGENCE_KEY_SIGNALS).toEqual(['potential', 'caution', 'risk']);
  });
});
