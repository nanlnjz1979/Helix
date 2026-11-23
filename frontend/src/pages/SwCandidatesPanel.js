import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Alert, Button, Card, Checkbox, Empty, Slider, Space, Spin, Statistic, Switch, Typography
} from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import { typedCongestionClient } from '../services/typedHelixApi';
import SwCandidateDrawer from './SwCandidateDrawer';

const { Text } = Typography;

// 参与候选筛选的相位。主升只展示数量，不提供勾选——研究只验证了
// 预热/启动两种环境，不能把「已经涨热」也包装成机会。
const STUDY_PHASES = ['预热', '启动'];

const GROUP_META = {
  notCrowded: {
    label: '不拥挤',
    mark: '✓',
    description: '自身换手分位低于阈值；研究里唯一被证实的正向层。'
  },
  moderate: {
    label: '涨幅温和',
    mark: '≈',
    description: '最大单日贡献未超阈值；排除靠单日跳涨拉起来的票。'
  },
  other: {
    label: '其他',
    mark: '·',
    description: '未通过当前分组规则，仅作对照。'
  },
  overheated: {
    label: '已过热',
    mark: '!',
    description: '自身换手分位 ≥90；只作风险提示，不进入正向候选。'
  }
};

const GROUP_ORDER = ['notCrowded', 'moderate', 'other', 'overheated'];

const RULE_ITEMS = [
  { key: 'notCrowded', label: '不拥挤' },
  { key: 'moderateGain', label: '涨幅温和' },
  { key: 'fundamental', label: '基本面' },
  { key: 'relStrong', label: '板块内强势' }
];

function formatPercent(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  const number = Number(value);
  return `${number > 0 ? '+' : ''}${number.toFixed(2)}%`;
}

function formatAmount(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  const number = Number(value);
  if (Math.abs(number) >= 1e8) return `${(number / 1e8).toFixed(2)} 亿`;
  if (Math.abs(number) >= 1e4) return `${(number / 1e4).toFixed(0)} 万`;
  return `${number.toFixed(0)} 元`;
}

function formatRoe(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  return Number(value).toFixed(2);
}

function returnClass(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '';
  return Number(value) > 0 ? 'is-up' : Number(value) < 0 ? 'is-down' : '';
}

function errorText(error) {
  return error?.response?.data?.message || error?.response?.data?.code
    || error?.message || '请求失败，请稍后重试';
}

/** 规则标签：通过用品牌色、未通过用弱化虚线；「强势」通过时反而是警示色。 */
function RuleTag({ rule, passed }) {
  const warning = rule === 'relStrong' && passed;
  return (
    <span className={`sw-candidates-rule-tag${passed ? ' is-pass' : ' is-fail'}${warning ? ' is-warning' : ''}`}>
      {passed ? '✓' : '✕'} {RULE_ITEMS.find((item) => item.key === rule)?.label}
    </span>
  );
}

/** 初始筛选条件：默认展示研究验证过的两个正向组，硬筛全部关闭。 */
function initialFilters() {
  return {
    phases: [...STUDY_PHASES],
    selfQuantileMax: 70,
    enableNotCrowded: true,
    singleDayShareMax: 0.4,
    enableModerateGain: true,
    enableFundamental: false,
    enableRelStrong: false,
    relStrengthMin: 15
  };
}

function serverParamsOf(filters) {
  return {
    selfQuantileMax: filters.selfQuantileMax,
    relStrengthMin: filters.relStrengthMin,
    singleDayShareMax: filters.singleDayShareMax,
    enableNotCrowded: filters.enableNotCrowded,
    enableModerateGain: filters.enableModerateGain,
    enableFundamental: filters.enableFundamental,
    enableRelStrong: filters.enableRelStrong
  };
}

/** 参数未变时保持旧对象，避免防抖计时器把同一个请求再打一次。 */
function sameServerParams(left, right) {
  return left.selfQuantileMax === right.selfQuantileMax
    && left.relStrengthMin === right.relStrengthMin
    && left.singleDayShareMax === right.singleDayShareMax
    && left.enableNotCrowded === right.enableNotCrowded
    && left.enableModerateGain === right.enableModerateGain
    && left.enableFundamental === right.enableFundamental
    && left.enableRelStrong === right.enableRelStrong;
}

function RuleControl({ title, enabled, onToggle, valueText, children, hint, warning }) {
  return (
    <div className={`sw-candidates-rule${warning ? ' is-warning' : ''}`}>
      <div className="sw-candidates-rule-head">
        <Switch size="small" checked={enabled} onChange={onToggle} aria-label={title} />
        <span className="sw-candidates-rule-title">{title}</span>
        <span className="sw-candidates-rule-value">{valueText}</span>
      </div>
      {children}
      <div className="sw-candidates-rule-hint">{hint}</div>
    </div>
  );
}

export default function SwCandidatesPanel({ level, dark, onOpenIndustry }) {
  const [filters, setFilters] = useState(initialFilters);
  const [debouncedServer, setDebouncedServer] = useState(() => serverParamsOf(initialFilters()));
  const [state, setState] = useState({ loading: true, error: null, data: null });
  const [reloadKey, setReloadKey] = useState(0);
  const [selected, setSelected] = useState(null);

  const update = useCallback((patch) => {
    setFilters((previous) => ({ ...previous, ...patch }));
  }, []);

  const togglePhase = useCallback((phase) => {
    setFilters((previous) => {
      const has = previous.phases.includes(phase);
      const phases = has
        ? previous.phases.filter((item) => item !== phase)
        : [...previous.phases, phase];
      return { ...previous, phases };
    });
  }, []);

  // 阈值滑杆会连续触发 onChange；等服务端参数稳定 350ms 再请求，
  // 避免拖动一次就打出十几个 2-5 秒的 ClickHouse 查询。
  useEffect(() => {
    const next = serverParamsOf(filters);
    const timer = setTimeout(() => {
      setDebouncedServer((previous) => (
        sameServerParams(previous, next) ? previous : next
      ));
    }, 350);
    return () => clearTimeout(timer);
  }, [
    filters.selfQuantileMax, filters.relStrengthMin, filters.singleDayShareMax,
    filters.enableNotCrowded, filters.enableModerateGain,
    filters.enableFundamental, filters.enableRelStrong
  ]);

  useEffect(() => {
    let cancelled = false;
    setState((previous) => ({ ...previous, loading: true, error: null }));
    typedCongestionClient.getSwCandidates({ level, ...debouncedServer })
      .then((data) => {
        if (!cancelled) setState({ loading: false, error: null, data });
      })
      .catch((error) => {
        if (!cancelled) setState({ loading: false, error, data: null });
      });
    return () => { cancelled = true; };
  }, [level, debouncedServer, reloadKey]);

  const data = state.data;
  const phaseCounts = useMemo(() => {
    const counts = Object.fromEntries(['预热', '启动', '主升'].map((phase) => [phase, 0]));
    (data?.industries || []).forEach((item) => {
      if (counts[item.phase] !== undefined) counts[item.phase] += 1;
    });
    return counts;
  }, [data]);

  const visibleStocks = useMemo(() => {
    const phases = new Set(filters.phases);
    return (data?.stocks || []).filter((row) => phases.has(row.industryPhase));
  }, [data, filters.phases]);

  const groups = useMemo(() => {
    const map = new Map(GROUP_ORDER.map((key) => [key, []]));
    visibleStocks.forEach((row) => {
      const key = map.has(row.group) ? row.group : 'other';
      map.get(key).push(row);
    });
    return GROUP_ORDER
      .map((key) => ({ key, rows: map.get(key) }))
      .filter((group) => group.rows.length > 0);
  }, [visibleStocks]);

  const negativeCount = visibleStocks.filter((row) => !row.overheated).length;
  const hotCount = visibleStocks.filter((row) => row.overheated).length;
  const selectedPhaseLabel = filters.phases.length === STUDY_PHASES.length
    ? '预热 + 启动'
    : filters.phases.length
      ? filters.phases.join(' + ')
      : '未选';

  return (
    <div className="sw-candidates">
      <div className="sw-candidates-layout">
        <aside className="sw-candidates-filters">
          <Card size="small" title="筛选条件">
            <div className="sw-candidates-filter-block">
              <div className="sw-candidates-filter-title">板块环境</div>
              {['预热', '启动', '主升'].map((phase) => {
                const disabled = phase === '主升';
                const checked = filters.phases.includes(phase);
                return (
                  <label
                    key={phase}
                    className={`sw-candidates-phase-option${disabled ? ' is-disabled' : ''}`}
                  >
                    <Checkbox
                      checked={checked}
                      disabled={disabled}
                      onChange={() => togglePhase(phase)}
                    />
                    <span className="sw-candidates-phase-dot" data-phase={phase} />
                    <span className="sw-candidates-phase-name">{phase}</span>
                    <span className="sw-candidates-phase-count">{phaseCounts[phase]}</span>
                    {disabled && <span className="sw-candidates-phase-note">不参与</span>}
                  </label>
                );
              })}
              <div className="sw-candidates-filter-hint">
                只研究预热（潜力）与启动（顺势）板块；主升已热，不纳入候选。
              </div>
            </div>

            <div className="sw-candidates-filter-block">
              <div className="sw-candidates-filter-title">个股规则</div>
              <RuleControl
                title="不拥挤"
                enabled={filters.enableNotCrowded}
                onToggle={(checked) => update({ enableNotCrowded: checked })}
                valueText={`≤ ${filters.selfQuantileMax}`}
                hint="自身换手分位越低越好。研究里唯一被证实的正向层（20 日胜率 48.5%）。"
              >
                <Slider
                  min={30}
                  max={90}
                  step={5}
                  value={filters.selfQuantileMax}
                  onChange={(value) => update({ selfQuantileMax: value })}
                  disabled={!filters.enableNotCrowded}
                  tooltip={{ formatter: (value) => `${value} 分位` }}
                />
              </RuleControl>

              <RuleControl
                title="涨幅温和"
                enabled={filters.enableModerateGain}
                onToggle={(checked) => update({ enableModerateGain: checked })}
                valueText={`单日 ≤ ${(filters.singleDayShareMax * 100).toFixed(0)}%`}
                hint="最大单日涨幅占总涨幅的比例；排除靠一天跳涨拉起来的票（研究口径 20 日胜率 46.7%）。20 日没涨的票该指标无定义，不计入本组。"
              >
                <Slider
                  min={0.2}
                  max={0.8}
                  step={0.05}
                  value={filters.singleDayShareMax}
                  onChange={(value) => update({ singleDayShareMax: Number(value.toFixed(2)) })}
                  disabled={!filters.enableModerateGain}
                  tooltip={{ formatter: (value) => `${(value * 100).toFixed(0)}%` }}
                />
              </RuleControl>

              <RuleControl
                title="基本面为正"
                enabled={filters.enableFundamental}
                onToggle={(checked) => update({ enableFundamental: checked })}
                valueText={filters.enableFundamental ? '硬筛' : '不筛'}
                hint="要求最新已披露报告期的 ROE 与经营现金流都为正；默认关闭，只作噪音过滤。"
              />

              <RuleControl
                title="板块内强势"
                enabled={filters.enableRelStrong}
                onToggle={(checked) => update({ enableRelStrong: checked })}
                valueText={`≥ ${filters.relStrengthMin} pct`}
                warning
                hint="研究证伪：开启后 20 日胜率从 45.6% 掉到 37.0%，均值 +0.91% → -1.64%。默认关闭，只作过热对照。"
              >
                <Slider
                  min={5}
                  max={30}
                  step={5}
                  value={filters.relStrengthMin}
                  onChange={(value) => update({ relStrengthMin: value })}
                  disabled={!filters.enableRelStrong}
                  tooltip={{ formatter: (value) => `≥ ${value} pct` }}
                />
              </RuleControl>
            </div>
          </Card>
        </aside>

        <section className="sw-candidates-results">
          {state.error && (
            <Alert
              type="error"
              showIcon
              message="板块机会筛选加载失败"
              description={errorText(state.error)}
              action={<Button aria-label="重试" icon={<ReloadOutlined />} onClick={() => setReloadKey((key) => key + 1)}>重试</Button>}
            />
          )}

          {!state.error && (
            <>
              <div className="sw-candidates-summary">
                <Card size="small">
                  <Statistic
                    title="候选（列表）"
                    value={negativeCount}
                    suffix={<span className="sw-candidates-stat-suffix">/ 服务端 {data?.summary?.candidateCount ?? '--'}</span>}
                  />
                </Card>
                <Card size="small">
                  <Statistic
                    title="研究板块"
                    value={filters.phases.length}
                    suffix={<span className="sw-candidates-stat-suffix">/ 全部 {data?.summary?.studyIndustryCount ?? '--'}</span>}
                  />
                </Card>
                <Card size="small">
                  <Statistic
                    title="已过热（列表）"
                    value={hotCount}
                    valueStyle={hotCount > 0 ? { color: 'var(--hx-danger)' } : undefined}
                    suffix={<span className="sw-candidates-stat-suffix">/ 服务端 {data?.summary?.overheatedCount ?? '--'}</span>}
                  />
                </Card>
              </div>

              <Card
                size="small"
                className="sw-candidates-result-card"
                title="候选个股"
                extra={(
                  <Space size={8}>
                    {state.loading && <Spin size="small" />}
                    <Text type="secondary">
                      {data ? `数据日期 ${data.asOf}` : '按规则筛出的候选集，不是收益预测'}
                    </Text>
                  </Space>
                )}
              >
                {state.loading && !data && (
                  <div className="sw-candidates-loading" aria-live="polite">正在计算候选...</div>
                )}
                {!state.loading && !visibleStocks.length && (
                  <Empty description="当前条件下没有候选" />
                )}
                {Boolean(visibleStocks.length) && groups.map((group) => {
                  const meta = GROUP_META[group.key];
                  return (
                    <div key={group.key} className={`sw-candidates-group is-${group.key}`}>
                      <div className="sw-candidates-group-head">
                        <span className="sw-candidates-group-mark">{meta.mark}</span>
                        <span className="sw-candidates-group-title">{meta.label}</span>
                        <span className="sw-candidates-group-count">{group.rows.length} 只</span>
                        <span className="sw-candidates-group-desc">{meta.description}</span>
                      </div>
                      <div className="sw-candidates-group-rows">
                        {group.rows.map((row) => (
                          <button
                            key={`${row.code}-${row.industry}`}
                            type="button"
                            className="sw-candidates-row"
                            aria-label={`查看${row.name || row.code}的候选依据`}
                            onClick={() => setSelected(row)}
                          >
                            <span className="sw-candidates-row-main">
                              <span className="sw-candidates-row-name">{row.name || row.code}</span>
                              <span className="sw-candidates-row-code">{row.code}</span>
                              <span className="sw-candidates-row-industry">
                                <i className="sw-candidates-phase-dot" data-phase={row.industryPhase} />
                                {row.industry}
                                <em>{row.industryPhase}</em>
                              </span>
                            </span>
                            <span className="sw-candidates-row-metrics">
                              <span>
                                <em>20日</em>
                                <b className={returnClass(row.return20)}>{formatPercent(row.return20)}</b>
                              </span>
                              <span>
                                <em>相对板块</em>
                                <b className={returnClass(row.relStrength)}>{formatPercent(row.relStrength)}</b>
                              </span>
                              <span className="sw-candidates-quantile">
                                <em>自身分位</em>
                                <b>{row.selfTurnoverQuantile === null ? '--' : Number(row.selfTurnoverQuantile).toFixed(0)}</b>
                                <i>
                                  <span style={{ width: `${Math.max(2, Math.min(100, Number(row.selfTurnoverQuantile) || 0))}%` }} />
                                </i>
                              </span>
                              <span>
                                <em>日均成交</em>
                                <b>{formatAmount(row.amount20)}</b>
                              </span>
                            </span>
                            <span className="sw-candidates-row-rules">
                              {RULE_ITEMS.map((rule) => (
                                <RuleTag key={rule.key} rule={rule.key} passed={row.rules[rule.key]} />
                              ))}
                            </span>
                          </button>
                        ))}
                      </div>
                    </div>
                  );
                })}
                <div className="sw-candidates-note">
                  列表按「每板块最多 5 只 + 每板块过热 2 只 + 总量 300 条」截断；
                  服务端共筛出 {data?.summary?.candidateCount ?? '--'} 只正向候选、
                  {data?.summary?.overheatedCount ?? '--'} 只过热警示。
                  当前板块范围：{selectedPhaseLabel}。
                </div>
              </Card>

              <div className="sw-candidates-research-note">
                <div className="sw-candidates-research-title">研究口径（2022-01 ~ 2026-10，169 万样本）</div>
                <div>
                  · 潜在/顺势板块只说明「环境」；个股层面，<b>不拥挤</b>是唯一被证实的正向层（与「有财务数据」同层对比，20 日胜率 48.5% vs 45.6%，
                  均值 +0.97% vs +0.91%；市场基准 49.9%，优势在赔率与波动）。
                </div>
                <div>
                  · <b>板块内强势</b>是负向因子：与「有财务数据」同层对比，胜率 45.6% → 37.0%，均值 +0.91% → -1.64%，所以默认关闭，只作过热对照。
                </div>
                <div>
                  · 研究分桶时「20 日没涨」的票会算作通过<b>涨幅质量</b>（该指标无定义，无法证伪）；页面口径更严格：总涨幅不为正就不计「涨幅温和」，
                  免得把跌了两成的票标成温和。因此页面的「涨幅温和」组是研究口径的子集，胜率数字取自研究。
                </div>
                <div>
                  · 已知偏差：行业成分取当前快照（幸存者偏差）、样本高度重叠（同一只票连续多日入选）、结论只在样本期行情结构内成立。
                  本功能是规则筛选器，不产生买卖建议，也不做回测。
                </div>
              </div>
            </>
          )}
        </section>
      </div>

      <SwCandidateDrawer
        open={Boolean(selected)}
        candidate={selected}
        asOf={data?.asOf}
        dark={dark}
        onClose={() => setSelected(null)}
        onOpenIndustry={(industry, asOf) => {
          setSelected(null);
          onOpenIndustry?.(industry, asOf);
        }}
      />
    </div>
  );
}
