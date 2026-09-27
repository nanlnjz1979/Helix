import React, { useCallback, useEffect, useState } from 'react';
import { typedEntitlementClient } from '../services/typedHelixApi';
import './Entitlements.css';

function displayValue(value) {
  return value === null || value === undefined || value === '' ? '--' : String(value);
}

export default function Entitlements() {
  const [state, setState] = useState({ loading: true, error: false, ledgerError: false, entitlements: null, points: null, usage: null, ledger: null });

  const load = useCallback(async () => {
    setState((current) => ({ ...current, loading: true, error: false }));
    try {
      const [entitlementResult, pointsResult, usageResult, ledgerResult] = await Promise.allSettled([
        typedEntitlementClient.getMine(),
        typedEntitlementClient.getPointsAccount(),
        typedEntitlementClient.getUsage(),
        typedEntitlementClient.getLedger({ pageSize: 25 })
      ]);
      if ([entitlementResult, pointsResult, usageResult].some((result) => result.status === 'rejected')) {
        throw entitlementResult.status === 'rejected' ? entitlementResult.reason : pointsResult.reason;
      }
      setState({
        loading: false,
        error: false,
        ledgerError: ledgerResult.status === 'rejected',
        entitlements: entitlementResult.value,
        points: pointsResult.value,
        usage: usageResult.value,
        ledger: ledgerResult.status === 'fulfilled' ? ledgerResult.value : null
      });
    } catch (error) {
      setState({ loading: false, error: true, ledgerError: false, entitlements: null, points: null, usage: null, ledger: null });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  if (state.loading) {
    return <section className="entitlements-page"><h2>积分与权益</h2><p>正在加载权益信息…</p></section>;
  }

  if (state.error) {
    return <section className="entitlements-page"><h2>积分与权益</h2><p>权益暂时不可用</p><button type="button" onClick={load}>重试</button></section>;
  }

  const category = state.entitlements?.category;
  const limits = state.entitlements?.limits || {};
  const permissions = state.entitlements?.permissions || [];
  const overrides = state.entitlements?.overrides || [];
  const points = state.points || {};
  const usage = state.usage || {};
  const ledgerItems = state.ledger?.items || [];
  const ledgerTypeLabels = {
    GRANT: '发放',
    ADMIN_ADJUSTMENT: '管理员调整',
    HOLD: '冻结',
    SETTLE: '结算',
    RELEASE: '释放',
    REFUND: '退款',
    EXPIRE: '过期'
  };

  return (
    <section className="entitlements-page" aria-label="积分与权益">
      <div className="page-header">
        <div><h2>积分与权益</h2><p>当前权限、资源额度和积分账户均由服务端决定。</p></div>
      </div>
      <div className="stats-grid">
        <div className="stat-card"><span>人员类别</span><strong>{displayValue(category?.name)}</strong><small>策略版本 {displayValue(state.entitlements?.policyVersion)}</small></div>
        <div className="stat-card"><span>可用积分</span><strong>{displayValue(points.availableBalance)}</strong><small>{displayValue(points.currencyCode)}</small></div>
        <div className="stat-card"><span>冻结积分</span><strong>{displayValue(points.heldBalance)}</strong><small>运行中的回测预留</small></div>
        <div className="stat-card"><span>已过期积分</span><strong>{displayValue(points.expiredBalance)}</strong><small>不可恢复</small></div>
        <div className="stat-card"><span>并发回测</span><strong>{displayValue(usage.concurrentUsed)}</strong><small>当前运行槽位</small></div>
        <div className="stat-card"><span>今日回测</span><strong>{displayValue(usage.dailyUsed)}</strong><small>UTC 自然日已占用</small></div>
      </div>
      <div className="content-section">
        <h3>功能权限</h3>
        {permissions.length ? <ul className="permission-list">{permissions.map((permission) => <li key={permission}>{permission}</li>)}</ul> : <p>当前没有已启用的功能权限。</p>}
      </div>
      <div className="content-section">
        <h3>资源额度</h3>
        {Object.keys(limits).length ? <dl className="limit-list">{Object.entries(limits).map(([key, value]) => <div key={key}><dt>{key}</dt><dd>{displayValue(value)}</dd></div>)}</dl> : <p>当前没有可展示的资源额度。</p>}
      </div>
      {overrides.length > 0 && <div className="content-section"><h3>临时例外</h3><ul className="permission-list">{overrides.map((override, index) => <li key={`${override.scope}-${index}`}>{displayValue(override.scope)}</li>)}</ul></div>}
      <div className="content-section">
        <div className="section-heading"><h3>积分流水</h3><span>只读账本</span></div>
        {state.ledgerError ? <p>积分流水暂时不可用</p> : ledgerItems.length === 0 ? <p>暂无积分流水</p> : (
          <div className="ledger-table-wrap">
            <table className="ledger-table">
              <thead><tr><th>时间</th><th>类型</th><th>变动</th><th>可用变化</th><th>冻结变化</th></tr></thead>
              <tbody>{ledgerItems.map((entry) => <tr key={entry.id}>
                <td>{entry.createdAt ? new Date(entry.createdAt).toLocaleString() : '--'}</td>
                <td><span className={`ledger-type ledger-type-${String(entry.type || '').toLowerCase()}`}>{ledgerTypeLabels[entry.type] || entry.type || '--'}</span></td>
                <td>{displayValue(entry.amount)}</td>
                <td>{displayValue(entry.availableDelta)}</td>
                <td>{displayValue(entry.heldDelta)}</td>
              </tr>)}</tbody>
            </table>
          </div>
        )}
      </div>
    </section>
  );
}
