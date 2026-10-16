import React from 'react';
import { Link } from 'react-router-dom';
import './helpDocs.css';

// 文案依据：QWeSDK m/core/trading_cost_manager.py（费率与最低佣金）、
// m/core/order_manager.py:101/:183（滑点加在成交价上）。这些值是引擎构造时的默认值，
// 平台当前不暴露任何调整入口，所以这里写死就是实际口径，不写"可配置"。
const COSTS = [
  ['佣金', '成交额 × 万分之 1', '买卖双向', '单笔不足 5 元按 5 元收'],
  ['印花税', '成交额 × 千分之 1', '仅卖出', '—'],
  ['过户费', '成交额 × 十万分之 2', '买卖双向', '—'],
  ['滑点', '0.01 元/股', '买卖双向', '买入成交价 = 请求价 + 0.01；卖出 = 请求价 − 0.01']
];

export default function CostsGuide() {
  return (
    <article className="help-doc">
      <h1>回测成本口径</h1>
      <p className="help-lead">回测里模拟的成交成本是平台固定口径，创建回测时不可调整。</p>

      <div className="help-callout">
        <strong>这些成本已经计进结果。</strong>
        <p>
          每笔成交的佣金、印花税和过户费都记在成交明细里；个股盈亏是<strong>含费后</strong>的净值。
          你看到的收益率不是毛收益。
        </p>
      </div>

      <section>
        <h2>一次成交会扣哪些</h2>
        <table>
          <thead>
            <tr><th>项目</th><th>费率</th><th>方向</th><th>说明</th></tr>
          </thead>
          <tbody>
            {COSTS.map(([name, rate, side, note]) => (
              <tr key={name}><td>{name}</td><td>{rate}</td><td>{side}</td><td>{note}</td></tr>
            ))}
          </tbody>
        </table>
        <p>
          滑点最容易被忽略：它不显示成一项费用，而是<strong>直接加在成交价上</strong>。
          所以策略请求的价和成交明细里记的成交价会差 0.01 元。
        </p>
      </section>

      <section>
        <h2>在哪看</h2>
        <p>
          每笔成交的佣金 / 印花税 / 过户费在<Link to="/backtests">回测运行</Link>的成交明细里；
          结果页的个股盈亏（热力图与 Top 5）用的就是含这些费用的口径。
        </p>
      </section>

      <section>
        <h2>别和因子研究页的收益对比</h2>
        <p>
          因子研究页的结果是<strong>毛收益</strong>，页面上会明确标注「未模拟手续费、滑点、停牌、ST、涨跌停」。
          那是另一条计算链路，不要把它和策略回测的收益直接放在一起比较。
        </p>
      </section>
    </article>
  );
}
