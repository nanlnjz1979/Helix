import React, { useMemo, useState } from 'react';
import './helpDocs.css';

// 文案依据：docs/Helix-设计文档.html（术语与错误码字典）§1 核心术语、§2 回测状态。
// 只搬运文档里已有的定义，不新增说法。
export const TERMS = [
  ['策略', 'Strategy', '用户拥有的量化策略资产。'],
  ['策略版本', 'Strategy Version', '不可变的代码、参数定义和元数据快照。'],
  ['模板', 'Template', '可发布、可克隆的策略来源。'],
  ['回测任务', 'Backtest Run', '一次不可变的回测执行记录，不覆盖历史任务。'],
  ['RunSpec', 'RunSpec', 'Worker 执行所需的完整冻结输入。'],
  ['数据集版本', 'Dataset Version', '指定版本和 manifest 的只读历史数据集合。'],
  ['成本模型', 'Cost Model', '回测成交时扣除的佣金、印花税和过户费；当前是平台固定口径，不按版本配置。'],
  ['风控规则集', 'Risk Rule Set', '仓位、暴露、止损和市场限制的版本化规则。'],
  ['人员类别', 'Member Category', '用户默认业务身份和权益策略，不等同于 RBAC 角色。'],
  ['临时例外', 'Entitlement Override', '有原因和到期时间的单用户权限或额度覆盖。'],
  ['积分冻结', 'Hold', '创建任务时预留的内部使用额度。'],
  ['积分结算', 'Settle', '任务完成后按实际资源用量确认的积分变化。'],
  ['产物', 'Artifact', '完整结果、日志、报告或导出文件及其校验元数据。']
];

export const RUN_STATUS = [
  ['created', '已创建', '服务端已持久化任务，尚未投递。'],
  ['submitting', '提交中', 'Outbox 或 Gateway 正在投递。'],
  ['queued', '排队中', '已进入队列，等待 Worker。'],
  ['running', '运行中', 'Worker 正在执行。'],
  ['persisting', '正在保存结果', '正在校验并登记结果和产物。'],
  ['succeeded', '成功', '结果和产物已校验，可读取。'],
  ['cancelling', '取消中', '已请求安全停止，尚未确认终止。'],
  ['cancelled', '已取消', 'Worker 或 watchdog 已确认停止。'],
  ['failed', '失败', '任务不可恢复地失败，可按快照重试。'],
  ['timed_out', '已超时', '超过资源或时间限制，已终止。']
];

const hit = (query, ...fields) => !query || fields.join(' ').toLowerCase().includes(query);

export default function Glossary() {
  const [query, setQuery] = useState('');
  const q = query.trim().toLowerCase();
  const terms = useMemo(() => TERMS.filter(([cn, en, def]) => hit(q, cn, en, def)), [q]);
  const statuses = useMemo(() => RUN_STATUS.filter(([code, label, def]) => hit(q, code, label, def)), [q]);

  return (
    <article className="help-doc">
      <h1>术语表</h1>
      <p className="help-lead">Helix 里几个高频概念，以及回测任务的十个状态。</p>

      <label htmlFor="glossary-search">搜索</label>
      <div>
        <input
          id="glossary-search"
          className="help-search"
          value={query}
          placeholder="搜索术语或状态…"
          onChange={(event) => setQuery(event.target.value)}
        />
      </div>

      {terms.length === 0 && statuses.length === 0 && <p className="help-empty">没有匹配的术语。</p>}

      {terms.length > 0 && (
        <section>
          <h2>核心术语</h2>
          <table>
            <thead>
              <tr><th>术语</th><th>英文/代码</th><th>定义</th></tr>
            </thead>
            <tbody>
              {terms.map(([cn, en, def]) => (
                <tr key={cn}><td>{cn}</td><td><code>{en}</code></td><td>{def}</td></tr>
              ))}
            </tbody>
          </table>
        </section>
      )}

      {statuses.length > 0 && (
        <section>
          <h2>回测状态</h2>
          <table>
            <thead>
              <tr><th>状态</th><th>用户文案</th><th>含义</th></tr>
            </thead>
            <tbody>
              {statuses.map(([code, label, def]) => (
                <tr key={code}><td><code>{code}</code></td><td>{label}</td><td>{def}</td></tr>
              ))}
            </tbody>
          </table>
        </section>
      )}
    </article>
  );
}
