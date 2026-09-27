import React from 'react';
import { useNavigate } from 'react-router-dom';
import './publicPages.css';
import './publicLanding.css';

const templates = [
  ['沪深300双均线趋势策略', '中等', '+12.50%', '-8.10%', '1.23', 'v3'],
  ['中证500低波动轮动', '低', '+9.20%', '-5.30%', '1.45', 'v1'],
  ['银行股股息再投资', '低', '+7.80%', '-3.90%', '1.61', 'v2']
];

function Brand() {
  return <div className="helix-brand"><span className="helix-mark">H</span><span>Helix 量化</span></div>;
}

function MiniPreview() {
  return (
    <div className="landing-preview">
      <div className="preview-bar"><span /><span /><span /><b>helix-quant.cn/dashboard</b></div>
      <div className="preview-body">
        <div className="preview-kpis">
          {['运行中|1|teal', '7日完成|8|blue', '策略数|3|blue', '告警|0|green'].map((item) => {
            const [label, value, tone] = item.split('|');
            return <div className="preview-kpi" key={label}><small>{label}</small><strong className={tone}>{value}</strong></div>;
          })}
        </div>
      <div className="preview-chart"><div className="chart-title">近期回测表现 · 沪深300双均线趋势策略</div><div className="chart-line" aria-hidden="true" /></div>
        {['沪深300双均线趋势策略|运行中|teal', '中证500低波动轮动|成功|green', '银行股股息再投资|失败|red'].map((item) => {
          const [name, status, tone] = item.split('|');
          return <div className="preview-task" key={name}><span>{name}</span><em className={tone}>● {status}</em></div>;
        })}
      </div>
    </div>
  );
}

export default function PublicLanding() {
  const navigate = useNavigate();
  return (
    <div className="public-page">
      <header className="public-header">
        <Brand />
        <nav>
          <a href="#templates">公开模板</a><a href="#method">回测方法</a><a href="#method">帮助文档</a>
          <button className="public-outline" onClick={() => navigate('/login')}>登录</button>
          <button className="public-primary" onClick={() => navigate('/register')}>免费开始研究</button>
        </nav>
      </header>

      <main>
        <section className="landing-hero">
          <div className="hero-copy">
            <div className="version-pill"><i />Helix Quant · 公开研究门户</div>
            <h1>可复现的量化<br />研究与回测</h1>
            <p>从版本化策略和真实数据开始，提交异步回测，查看统一口径的收益、风险、交易和运行环境。每个结果都能追溯到代码、参数、数据和 SDK 版本。</p>
            <div className="hero-actions"><button className="public-primary large" onClick={() => navigate('/register')}>免费开始研究</button><button className="public-outline large" onClick={() => navigate('/login')}>登录账号</button></div>
            <small>历史回测示例仅用于研究展示，不代表未来收益，不构成投资建议。</small>
            <div className="portal-evidence-row"><span><b>数据版本已锁定</b><small>复权 · 覆盖范围</small></span><span><b>运行环境可追溯</b><small>代码 Hash · QWeSDK</small></span><span><b>结构化结果</b><small>收益 · 回撤 · 交易</small></span></div>
          </div>
          <MiniPreview />
        </section>

        <section className="proof-strip">{[['异步回测', '任务排队执行，结果完全可复现'], ['版本化数据', '每次回测锁定数据版本与复权方式'], ['QWeSDK', '中国 A 股量化研究标准开发套件'], ['结构化结果', '统一指标口径、交易明细与运行快照']].map(([title, desc]) => <div key={title}><b>{title}</b><span>{desc}</span></div>)}</section>

        <section id="templates" className="public-section"><div className="section-heading"><div><h2>公开模板</h2><p>由平台提供的已验证策略模板，可克隆后按需修改</p></div><button className="public-outline" onClick={() => navigate('/login')}>查看全部模板</button></div>
          <div className="template-table-wrap"><table><thead><tr>{['模板名称', '适用市场', '风险等级', '版本', '示例收益', '最大回撤', '夏普比率', '操作'].map((x) => <th key={x}>{x}</th>)}</tr></thead><tbody>{templates.map((t) => <tr key={t[0]} onClick={() => navigate('/login')}><td className="template-name">{t[0]}</td><td>A股</td><td><span className={`risk ${t[1] === '低' ? 'low' : 'medium'}`}>{t[1]}</span></td><td><code>{t[5]}</code></td><td className="positive">{t[2]}</td><td className="negative">{t[3]}</td><td>{t[4]}</td><td><button className="link-button" onClick={(e) => { e.stopPropagation(); navigate('/login'); }}>查看详情 →</button></td></tr>)}</tbody></table><div className="table-note">⚠️ 以上示例收益均为历史回测结果，不代表未来实际收益，不构成投资建议。</div></div>
        </section>

        <section className="feature-band"><h2>为专业量化研究而设计</h2><div className="feature-grid">{[['⊙', '异步回测队列', '任务提交后异步执行，结果持久保存，保证可重现性。'], ['◈', '版本化策略管理', '每次保存生成新版本，支持版本 Diff 与恢复。'], ['⊟', '结构化结果分析', '统一收益、回撤、夏普指标与交易明细。'], ['◎', '数据质量保障', '版本化 A 股数据集，注明复权方式与覆盖范围。'], ['◫', '运行环境快照', '保存代码 Hash、参数、SDK 版本和镜像摘要。'], ['⊞', '积分与额度管理', '按人员类别分配回测次数与积分额度。']].map(([icon, title, desc]) => <article key={title}><strong>{icon}</strong><h3>{title}</h3><p>{desc}</p></article>)}</div></section>
      </main>
      <footer className="public-footer"><Brand /><span>回测方法　风险声明　服务条款　隐私政策</span><span>Helix 量化 © 2026</span></footer>
    </div>
  );
}
