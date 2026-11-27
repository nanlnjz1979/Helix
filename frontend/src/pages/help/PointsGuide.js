import React from 'react';
import { Link } from 'react-router-dom';
import './helpDocs.css';

// 文案依据：docs/Helix-设计文档.html（Helix量化管理需求文档）§6.7.1（人员类别与权限优先级）、
// §6.7.4（积分账户与回测结算）。不写充值、提现、付费套餐等未实现内容。
const LEDGER_TYPES = [
  ['发放', '按人员类别批量发放，或周期性赠送。'],
  ['管理员调整', '管理员对单用户作审计化调整，不能直接改余额。'],
  ['冻结', '创建回测时预留的报价积分。'],
  ['实际结算', '回测成功后按实际用量确认扣减。'],
  ['释放', '结算后释放未用掉的冻结部分。'],
  ['退款', '平台 / Worker / 数据服务故障时默认全额退回。'],
  ['过期', '到期未使用的赠送积分。']
];

export default function PointsGuide() {
  return (
    <article className="help-doc">
      <h1>积分说明</h1>
      <p className="help-lead">积分是平台内部的使用额度，用来计量回测等资源消耗。</p>

      <div className="help-callout">
        <strong>积分不是钱。</strong>
        <p>它不代表现金、充值资金、投资收益或可转让资产，也不能提现。余额和流水只反映你在平台内的资源使用。</p>
      </div>

      <section>
        <h2>一次回测的积分流程</h2>
        <ol className="help-steps">
          <li><strong>报价</strong>：选好数据频率与区间、标的数、是否生成报告 / 导出后，后端按你当前人员类别的策略算出本次预估积分。</li>
          <li><strong>冻结</strong>：积分足够时，后端在同一个事务里冻结报价积分并创建回测任务；不足则直接拒绝。前端只展示报价和余额，不能改扣分金额。</li>
          <li><strong>结算</strong>：回测成功后按实际用量结算，并把没用掉的冻结部分释放回可用余额。</li>
          <li><strong>退款</strong>：平台、Worker 或数据服务故障默认全额退回；你主动取消、任务超时或策略报错，按创建任务时冻结的那份类别策略执行。</li>
        </ol>
        <p>结算和退款都是幂等的——重复的回调不会重复扣减或重复退款。</p>
      </section>

      <section>
        <h2>流水里会出现哪些类型</h2>
        <table>
          <thead>
            <tr><th>类型</th><th>含义</th></tr>
          </thead>
          <tbody>
            {LEDGER_TYPES.map(([name, meaning]) => (
              <tr key={name}><td>{name}</td><td>{meaning}</td></tr>
            ))}
          </tbody>
        </table>
        <p>此外，克隆付费模板会在你和作者之间转移积分。所有流水都记录来源、原因、操作者、时间和关联任务，且不可修改。</p>
      </section>

      <section>
        <h2>额度和权限从哪来</h2>
        <p>
          你的可用功能、资源额度和积分规则由<strong>人员类别</strong>统一配置，管理员可以在类别上发布新版本，
          也可以给单个用户开有起止时间的<strong>临时例外</strong>。有效权限按这个顺序算：
          人员类别默认策略 → 用户例外覆盖 → 数据授权 / 资源归属 / 平台安全限制。
          类别调整只影响之后的新任务；已经跑过的回测会保留当时冻结的那份额度与积分快照。
        </p>
      </section>

      <section>
        <h2>在哪看</h2>
        <p>
          余额、冻结、即将过期和近期流水都在 <Link to="/credits">积分与权益</Link> 页；
          创建回测时页面上会显示本次预估积分和可用余额。
        </p>
      </section>
    </article>
  );
}
