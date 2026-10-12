import React, { useCallback, useEffect, useState } from 'react';
import { Skeleton, message } from 'antd';
import Table from '../components/SkeletonTable';
import { typedEntitlementClient } from '../services/typedHelixApi';
import './Entitlements.css';

// 积分流水类型：中文名 + 标签色（按语义着色，避免终态回退成灰）
const LEDGER_TYPE_LABELS = {
  GRANT: '发放',
  ADMIN_ADJUSTMENT: '管理员调整',
  HOLD: '冻结',
  SETTLE: '结算',
  RELEASE: '释放',
  REFUND: '退款',
  EXPIRE: '过期'
};
// 标签色按语义分组（用自定义色板而非 antd Tag，保证明暗两种底色下的对比度）
const LEDGER_TYPE_TONES = {
  GRANT: 'credit',
  RELEASE: 'credit',
  REFUND: 'credit',
  HOLD: 'hold',
  SETTLE: 'settle',
  ADMIN_ADJUSTMENT: 'admin',
  EXPIRE: 'neutral'
};

// 权限码拆成「功能域 · 动作」；未知码原样回退，不吞信息
const PERMISSION_DOMAINS = {
  BACKTEST: '回测',
  FACTOR_RESEARCH: '因子研究',
  SIMULATOR: '模拟交易',
  STRATEGY: '策略',
  TEMPLATE: '模板',
  DATASET: '数据集',
  POINT_MANAGEMENT: '积分管理',
  POINT: '积分',
  ADMIN: '管理'
};
const PERMISSION_ACTIONS = {
  CREATE: '创建',
  READ: '读取',
  WRITE: '写入',
  UPDATE: '修改',
  DELETE: '删除',
  EXPORT: '导出',
  RUN: '运行',
  EXECUTE: '执行',
  PUBLISH: '发布',
  MANAGE: '管理',
  ADJUST: '调整',
  GRANT: '发放'
};
const DOMAIN_ORDER = ['回测', '因子研究', '模拟交易', '策略', '模板', '数据集', '积分', '积分管理', '管理', '其他'];

// 资源额度：camelCase 键 → 中文名 + 单位
const LIMIT_META = {
  maxDateRangeDays: { label: '最长回测区间', unit: '天' },
  maxDailyBacktests: { label: '每日回测上限', unit: '次' },
  maxConcurrentBacktests: { label: '并发回测上限', unit: '个' },
  maxConcurrentRuns: { label: '并发回测上限', unit: '个' },
  maxStrategies: { label: '策略数量上限', unit: '个' },
  maxStrategyCount: { label: '策略数量上限', unit: '个' },
  maxFactorRunsPerDay: { label: '每日因子研究上限', unit: '次' },
  maxTemplates: { label: '模板数量上限', unit: '个' }
};
// 需要展示「已用 / 上限」的额度：键 → usage 字段
const QUOTA_META = {
  maxConcurrentBacktests: { usageKey: 'concurrentUsed', label: '并发回测', unit: '个' },
  maxConcurrentRuns: { usageKey: 'concurrentUsed', label: '并发回测', unit: '个' },
  maxDailyBacktests: { usageKey: 'dailyUsed', label: '今日回测', unit: '次' }
};
const SCOPE_LABELS = {
  backtest: '回测',
  factor_research: '因子研究',
  simulator: '模拟交易',
  strategy: '策略',
  template: '模板',
  points: '积分',
  dataset: '数据集'
};

const EMPTY = '--';
// 流水每页条数：后端是游标分页，配合上一页/下一页翻页
const LEDGER_PAGE_SIZE = 10;

function formatNumber(value) {
  if (value === null || value === undefined || value === '') return EMPTY;
  const number = Number(value);
  if (!Number.isFinite(number)) return String(value);
  return number.toLocaleString('zh-CN', { maximumFractionDigits: 2 });
}

/** 带符号的变动值：正负着色，0 与空值不加号。 */
function formatDelta(value) {
  if (value === null || value === undefined || value === '') return { text: EMPTY, tone: '' };
  const number = Number(value);
  if (!Number.isFinite(number)) return { text: String(value), tone: '' };
  if (number === 0) return { text: '0', tone: '' };
  return {
    text: `${number > 0 ? '+' : ''}${number.toLocaleString('zh-CN', { maximumFractionDigits: 2 })}`,
    tone: number > 0 ? 'is-up' : 'is-down'
  };
}

function formatDateTime(value) {
  if (!value) return EMPTY;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return String(value);
  const pad = (part) => String(part).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

/** 权限码 → { domain, action, code }，长前缀优先匹配以支持 FACTOR_RESEARCH 这类双词域。 */
function describePermission(code) {
  const raw = String(code || '').trim();
  if (!raw) return { domain: '其他', action: EMPTY, code: raw };
  const prefixes = Object.keys(PERMISSION_DOMAINS).sort((a, b) => b.length - a.length);
  for (const prefix of prefixes) {
    if (raw === prefix || raw.startsWith(`${prefix}_`)) {
      const actionKey = raw.slice(prefix.length).replace(/^_/, '');
      return {
        domain: PERMISSION_DOMAINS[prefix],
        action: PERMISSION_ACTIONS[actionKey] || actionKey || '权限',
        code: raw
      };
    }
  }
  return { domain: '其他', action: raw, code: raw };
}

/** 按功能域分组，域内保持后端返回顺序。 */
function groupPermissions(permissions) {
  const groups = new Map();
  permissions.forEach((code) => {
    const described = describePermission(code);
    if (!groups.has(described.domain)) groups.set(described.domain, []);
    groups.get(described.domain).push(described);
  });
  return [...groups.entries()]
    .sort((left, right) => {
      const li = DOMAIN_ORDER.indexOf(left[0]);
      const ri = DOMAIN_ORDER.indexOf(right[0]);
      return (li === -1 ? DOMAIN_ORDER.length : li) - (ri === -1 ? DOMAIN_ORDER.length : ri);
    })
    .map(([domain, items]) => ({ domain, items }));
}

/** 例外条目的变更摘要：优先展示增删权限，其余键原样列出。 */
function describeOverride(override) {
  const definition = override?.definition || {};
  const chips = [];
  const notes = [];
  if (Array.isArray(definition.addPermissions) && definition.addPermissions.length) {
    chips.push({ tone: 'add', text: `新增权限：${definition.addPermissions.map((code) => describePermission(code).action).join('、')}` });
  }
  if (Array.isArray(definition.removePermissions) && definition.removePermissions.length) {
    chips.push({ tone: 'remove', text: `移除权限：${definition.removePermissions.map((code) => describePermission(code).action).join('、')}` });
  }
  Object.entries(definition).forEach(([key, value]) => {
    if (key === 'addPermissions' || key === 'removePermissions') return;
    if (value === null || value === undefined) return;
    notes.push(`${key}：${Array.isArray(value) ? value.join('、') : String(value)}`);
  });
  const period = override?.startsAt
    ? `${formatDateTime(override.startsAt).slice(0, 10)} 起${override.expiresAt ? ` · ${formatDateTime(override.expiresAt).slice(0, 10)} 止` : ' · 永久'}`
    : '长期有效';
  return { chips, notes, period, scope: SCOPE_LABELS[override?.scope] || override?.scope || EMPTY, rawScope: override?.scope };
}

function Panel({ title, hint, children, span }) {
  return (
    <section className={`ent-panel${span ? ' ent-span' : ''}`}>
      <header className="ent-panel-head">
        <h3>{title}</h3>
        {hint ? <span className="ent-panel-hint">{hint}</span> : null}
      </header>
      {children}
    </section>
  );
}

function LoadingBlock() {
  return <Skeleton active title={false} paragraph={{ rows: 2 }} />;
}

export default function Entitlements() {
  const [state, setState] = useState({
    loading: true, error: false, ledgerError: false,
    entitlements: null, points: null, usage: null, ledger: null,
    ledgerCursor: null, ledgerHasNext: false,
    ledgerPageNumber: 1, ledgerCursorHistory: []
  });
  const [ledgerLoading, setLedgerLoading] = useState(false);

  const load = useCallback(async () => {
    setState((current) => ({ ...current, loading: true, error: false }));
    try {
      const [entitlementResult, pointsResult, usageResult, ledgerResult] = await Promise.allSettled([
        typedEntitlementClient.getMine(),
        typedEntitlementClient.getPointsAccount(),
        typedEntitlementClient.getUsage(),
        typedEntitlementClient.getLedger({ pageSize: LEDGER_PAGE_SIZE })
      ]);
      if ([entitlementResult, pointsResult, usageResult].some((result) => result.status === 'rejected')) {
        throw entitlementResult.status === 'rejected' ? entitlementResult.reason : pointsResult.reason;
      }
      const ledger = ledgerResult.status === 'fulfilled' ? ledgerResult.value : null;
      setState({
        loading: false,
        error: false,
        ledgerError: ledgerResult.status === 'rejected',
        entitlements: entitlementResult.value,
        points: pointsResult.value,
        usage: usageResult.value,
        ledger,
        ledgerCursor: ledger?.page?.nextCursor ?? null,
        ledgerHasNext: Boolean(ledger?.page?.hasNext),
        ledgerPageNumber: 1,
        ledgerCursorHistory: []
      });
    } catch (error) {
      setState({
        loading: false, error: true, ledgerError: false,
        entitlements: null, points: null, usage: null, ledger: null,
        ledgerCursor: null, ledgerHasNext: false,
        ledgerPageNumber: 1, ledgerCursorHistory: []
      });
    }
  }, []);

  // 后端是游标分页：用游标历史模拟页码，上一页取回上一页发起时的游标
  const goToNextLedgerPage = useCallback(async () => {
    if (!state.ledgerHasNext || !state.ledgerCursor || ledgerLoading) return;
    const cursor = state.ledgerCursor;
    setLedgerLoading(true);
    try {
      const page = await typedEntitlementClient.getLedger({ cursor, pageSize: LEDGER_PAGE_SIZE });
      setState((current) => ({
        ...current,
        ledger: page,
        ledgerCursor: page?.page?.nextCursor ?? null,
        ledgerHasNext: Boolean(page?.page?.hasNext),
        ledgerCursorHistory: [...current.ledgerCursorHistory, cursor],
        ledgerPageNumber: current.ledgerPageNumber + 1
      }));
    } catch (error) {
      message.error('加载下一页流水失败，请重试');
    } finally {
      setLedgerLoading(false);
    }
  }, [state.ledgerHasNext, state.ledgerCursor, ledgerLoading]);

  const goToPreviousLedgerPage = useCallback(async () => {
    if (state.ledgerPageNumber <= 1 || ledgerLoading) return;
    const cursor = state.ledgerPageNumber === 2 ? undefined : state.ledgerCursorHistory[state.ledgerPageNumber - 3];
    setLedgerLoading(true);
    try {
      const page = await typedEntitlementClient.getLedger({ cursor, pageSize: LEDGER_PAGE_SIZE });
      setState((current) => ({
        ...current,
        ledger: page,
        ledgerCursor: page?.page?.nextCursor ?? null,
        ledgerHasNext: Boolean(page?.page?.hasNext),
        ledgerCursorHistory: current.ledgerCursorHistory.slice(0, Math.max(0, current.ledgerPageNumber - 2)),
        ledgerPageNumber: current.ledgerPageNumber - 1
      }));
    } catch (error) {
      message.error('加载上一页流水失败，请重试');
    } finally {
      setLedgerLoading(false);
    }
  }, [state.ledgerPageNumber, state.ledgerCursorHistory, ledgerLoading]);

  useEffect(() => { load(); }, [load]);

  if (state.error) {
    return (
      <section className="entitlements-page" aria-label="积分与权益">
        <header className="ent-header">
          <div>
            <h2>积分与权益</h2>
            <p>当前权限、资源额度和积分账户均由服务端决定。</p>
          </div>
        </header>
        <div className="ent-panel ent-span">
          <div className="ent-error">
            <span>权益暂时不可用</span>
            <button type="button" onClick={load}>重试</button>
          </div>
        </div>
      </section>
    );
  }

  const { loading } = state;
  const category = state.entitlements?.category;
  const limits = state.entitlements?.limits || {};
  const permissions = state.entitlements?.permissions || [];
  const overrides = state.entitlements?.overrides || [];
  const points = state.points || {};
  const usage = state.usage || {};
  const ledgerItems = state.ledger?.items || [];

  const permissionGroups = groupPermissions(permissions);
  // 额度行：有配额的键展示「已用 / 上限 + 进度条」，其余键展示「值 + 单位」
  const limitRows = [
    ...Object.keys(limits)
      .filter((key) => QUOTA_META[key])
      .map((key) => {
        const meta = QUOTA_META[key];
        const limit = Number(limits[key]);
        const used = Number(usage[meta.usageKey] ?? 0);
        const pct = Number.isFinite(limit) && limit > 0 ? Math.min(used / limit, 1) : 0;
        return {
          key,
          label: meta.label,
          used: formatNumber(used),
          limit: Number.isFinite(limit) ? formatNumber(limit) : EMPTY,
          unit: meta.unit,
          pct,
          tone: pct >= 1 ? 'is-full' : pct >= 0.8 ? 'is-high' : ''
        };
      }),
    ...Object.entries(limits)
      .filter(([key]) => !QUOTA_META[key])
      .map(([key, value]) => ({
        key,
        label: LIMIT_META[key]?.label || key,
        text: `${value === null || value === undefined || value === '' ? EMPTY : formatNumber(value)}${LIMIT_META[key]?.unit ? ` ${LIMIT_META[key].unit}` : ''}`,
        pct: null,
        tone: ''
      }))
  ];

  const ledgerColumns = [
    { title: '时间', dataIndex: 'createdAt', width: 190, render: formatDateTime },
    {
      title: '类型',
      dataIndex: 'type',
      width: 120,
      render: (value) => (
        <span className={`ent-ledger-type tone-${LEDGER_TYPE_TONES[value] || 'neutral'}`}>
          {LEDGER_TYPE_LABELS[value] || value || EMPTY}
        </span>
      )
    },
    {
      title: '变动',
      dataIndex: 'amount',
      width: 110,
      align: 'right',
      render: (value) => {
        const delta = formatDelta(value);
        return <span className={`ent-delta ${delta.tone}`}>{delta.text}</span>;
      }
    },
    {
      title: '可用变化',
      dataIndex: 'availableDelta',
      width: 110,
      align: 'right',
      render: (value) => {
        const delta = formatDelta(value);
        return <span className={`ent-delta ${delta.tone}`}>{delta.text}</span>;
      }
    },
    {
      title: '冻结变化',
      dataIndex: 'heldDelta',
      width: 110,
      align: 'right',
      render: (value) => {
        const delta = formatDelta(value);
        return <span className={`ent-delta ${delta.tone}`}>{delta.text}</span>;
      }
    }
  ];

  return (
    <section className="entitlements-page" aria-label="积分与权益">
      <header className="ent-header">
        <div>
          <h2>积分与权益</h2>
          <p>当前权限、资源额度和积分账户均由服务端决定。</p>
        </div>
        <div className="ent-header-meta">
          <span className="ent-chip">{category?.name || (loading ? '加载中…' : EMPTY)}</span>
          <span className="ent-header-note">策略版本 {formatNumber(state.entitlements?.policyVersion)}</span>
        </div>
      </header>

      <div className="ent-board">
        <Panel title="积分账户">
          {loading ? <LoadingBlock /> : (
            <>
              <div className="ent-points-figure">
                <span className="ent-points-value">{formatNumber(points.availableBalance)}</span>
                {points.currencyCode ? <span className="ent-points-unit">{points.currencyCode}</span> : null}
              </div>
              <p className="ent-points-caption">可用积分</p>
              <dl className="ent-points-metrics">
                <div><dt>冻结积分</dt><dd>{formatNumber(points.heldBalance)}</dd><small>运行中的回测预留</small></div>
                <div><dt>已过期积分</dt><dd>{formatNumber(points.expiredBalance)}</dd><small>不可恢复</small></div>
              </dl>
            </>
          )}
        </Panel>

        <Panel title="资源额度" hint={usage.usageDate ? `统计日 ${usage.usageDate}` : null}>
          {loading ? <LoadingBlock /> : limitRows.length ? (
            <div className="ent-limits">
              {limitRows.map((row) => (
                <div className={`ent-limit ${row.tone}`} key={row.key} title={row.key}>
                  <div className="ent-limit-top">
                    <span className="ent-limit-label">{row.label}</span>
                    <span className="ent-limit-value">
                      {row.pct === null ? row.text : <>{row.used}<em> / {row.limit} {row.unit}</em></>}
                    </span>
                  </div>
                  {row.pct !== null ? (
                    <div className="ent-quota-bar" role="presentation">
                      <span style={{ width: `${Math.round(row.pct * 100)}%` }} />
                    </div>
                  ) : null}
                </div>
              ))}
            </div>
          ) : <div className="ent-empty">当前没有可展示的资源额度。</div>}
        </Panel>

        <Panel title="功能权限" hint={permissions.length ? `已启用 ${permissions.length} 项` : null} span>
          {loading ? <LoadingBlock /> : permissionGroups.length ? (
            <div className="ent-perms">
              {permissionGroups.map((group) => (
                <div className="ent-perm-group" key={group.domain}>
                  <span className="ent-perm-domain">{group.domain}</span>
                  <span className="ent-perm-chips">
                    {group.items.map((item) => (
                      <span className="ent-perm-chip" key={item.code} title={item.code}>{item.action}</span>
                    ))}
                  </span>
                </div>
              ))}
            </div>
          ) : <div className="ent-empty">当前没有已启用的功能权限。</div>}
        </Panel>

        {overrides.length > 0 && (
          <Panel title="临时例外" hint={`${overrides.length} 项`} span>
            <div className="ent-overrides">
              {overrides.map((override, index) => {
                const info = describeOverride(override);
                return (
                  <div className="ent-override" key={`${info.rawScope}-${index}`}>
                    <span className="ent-override-scope" title={info.rawScope}>{info.scope}</span>
                    {info.chips.map((chip) => (
                      <span className={`ent-override-chip is-${chip.tone}`} key={chip.text}>{chip.text}</span>
                    ))}
                    {info.notes.map((note) => <span className="ent-override-note" key={note}>{note}</span>)}
                    <span className="ent-override-period">{info.period}</span>
                  </div>
                );
              })}
            </div>
          </Panel>
        )}

        <Panel title="积分流水" hint="只读账本" span>
          {state.ledgerError ? (
            <div className="ent-empty">积分流水暂时不可用</div>
          ) : (
            <>
              <Table
                className="ent-ledger"
                rowKey="id"
                loading={loading || ledgerLoading}
                skeletonRows={6}
                columns={ledgerColumns}
                dataSource={ledgerItems}
                pagination={false}
                size="small"
                locale={{ emptyText: '暂无积分流水' }}
              />
              {!loading && ledgerItems.length > 0 ? (
                <div className="ent-ledger-foot">
                  <span className="ent-ledger-count">第 {state.ledgerPageNumber} 页 · 每页 {LEDGER_PAGE_SIZE} 条</span>
                  <div className="ent-ledger-pager">
                    <button
                      type="button"
                      className="ent-more"
                      onClick={goToPreviousLedgerPage}
                      disabled={state.ledgerPageNumber === 1 || ledgerLoading}
                    >上一页</button>
                    <button
                      type="button"
                      className="ent-more"
                      onClick={goToNextLedgerPage}
                      disabled={!state.ledgerHasNext || ledgerLoading}
                    >下一页</button>
                  </div>
                </div>
              ) : null}
            </>
          )}
        </Panel>
      </div>
    </section>
  );
}
