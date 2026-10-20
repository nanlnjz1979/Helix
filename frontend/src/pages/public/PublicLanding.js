import React, { useEffect } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import './publicPages.css';
import './publicLanding.css';

/*
 * 首屏之外的内容随滚动淡入一次。
 *
 * 用 IntersectionObserver 而不是监听 scroll——后者每帧都要读布局。
 * 两个兜底很重要：浏览器不支持、或用户开了「减少动态效果」时，直接把内容
 * 标成已显示。动效失败最多是没效果，不能把内容藏起来。
 */
function useRevealOnScroll() {
  useEffect(() => {
    const nodes = Array.from(document.querySelectorAll('[data-reveal]'));
    if (nodes.length === 0) return undefined;

    const reduceMotion = window.matchMedia
      && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (reduceMotion || typeof IntersectionObserver === 'undefined') {
      nodes.forEach((node) => node.classList.add('is-revealed'));
      return undefined;
    }

    const observer = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        if (!entry.isIntersecting) return;
        entry.target.classList.add('is-revealed');
        observer.unobserve(entry.target);
      });
    }, { threshold: 0.12, rootMargin: '0px 0px -8% 0px' });

    nodes.forEach((node) => observer.observe(node));
    return () => observer.disconnect();
  }, []);
}

// 只列平台确实提供的信息：名称、适用市场、风险等级、版本。
// 这里不放收益率/回撤/夏普——没有公开接口支撑，编造业绩数字再配一句免责声明是不合适的。
const templates = [
  ['沪深300双均线趋势策略', '中等', 'v3'],
  ['中证500低波动轮动', '低', 'v1'],
  ['银行股股息再投资', '低', 'v2']
];

const capabilities = [
  ['异步回测队列', '任务提交后进入队列异步执行，结果持久保存，重复运行可复现。'],
  ['版本化策略管理', '每次保存生成新版本，支持版本对比与回滚，改动可追溯。'],
  ['结构化结果分析', '收益、回撤、夏普与交易明细按统一口径产出，结果之间可直接比对。'],
  ['数据质量保障', '版本化 A 股数据集，注明复权方式与覆盖范围，回测锁定到具体版本。'],
  ['运行环境快照', '保存代码 Hash、参数、SDK 版本与镜像摘要。'],
  ['积分与额度管理', '按人员类别分配回测次数与积分额度。']
];

// 右栏说明的是「一次回测留下了什么」，不是一张假仪表盘。
// 只写字段和它们的作用，不放任何具体数值——没有公开接口支撑的业绩数字，
// 编出来经不起追问，也和这个页面想说明的事无关。
const manifest = [
  ['策略代码', '沪深300双均线趋势策略 v3', 'sha256 4f9c…a71e'],
  ['策略参数', '随运行快照固化', '可逐项对比、回填与恢复'],
  ['数据集', '数据版本已锁定', 'A股日线 · 后复权 · 区间固定'],
  ['运行环境', 'QWeSDK', '版本号、镜像摘要与依赖版本'],
  ['结构化结果', '收益、回撤、交易、持仓', '统一口径，结果之间可直接比对']
];

// 一次运行的阶段，用来示意「提交之后平台做了什么」。时间戳是示意的，不是真实运行。
const runLog = [
  ['09:30:12', '提交', '队列 #3'],
  ['09:30:13', '锁定', '数据集 · 后复权 · 区间固定'],
  ['09:31:02', '完成', 'checksum 8a1f…c04d', 'ok']
];

function Brand() {
  return <div className="helix-brand"><span className="helix-mark">H</span><span>Helix 量化</span></div>;
}

function RunPanel() {
  return (
    <div className="hero-record">
      <aside className="hero-panel" aria-label="回测运行记录示意">
        <div className="panel-head">
          <span className="panel-label"><i />运行记录</span>
          <code>bt_20261018T093012Z_7F3A2C91</code>
        </div>
        <dl className="panel-rows">
          {manifest.map(([key, value, note]) => (
            <div className="panel-row" key={key}>
              <dt>{key}</dt>
              <dd><span>{value}</span><small>{note}</small></dd>
            </div>
          ))}
        </dl>
        <div className="panel-log" aria-hidden="true">
          {runLog.map(([time, stage, detail, tone]) => (
            <div key={time}>
              <span>{time}</span><em>{stage}</em><span className={tone}>{detail}</span>
            </div>
          ))}
        </div>
      </aside>
      <p className="panel-note">以上为界面示意，不含真实运行数据。登录后可查看自己每次运行的完整记录。</p>
    </div>
  );
}

export default function PublicLanding() {
  const navigate = useNavigate();
  useRevealOnScroll();
  return (
    <div className="public-page">
      <header className="public-header">
        <Brand />
        <nav>
          <a href="#templates">策略模板</a><a href="#capabilities">平台能力</a>
          <button className="public-light" onClick={() => navigate('/login')}>登录</button>
          <button className="public-primary" onClick={() => navigate('/register')}>免费开始研究</button>
        </nav>
      </header>

      <main>
        <section className="landing-hero">
          <div className="hero-copy">
            <p className="hero-tag"><span>Helix Quant · 公开研究门户</span></p>
            <h1>可复现的量化<br />研究与回测</h1>
            <p className="hero-lede">从版本化策略和真实数据开始，提交异步回测，查看统一口径的收益、风险、交易和运行环境。每个结果都能追溯到代码、参数、数据和 SDK 版本。</p>
            <div className="hero-actions">
              <button className="public-primary large" onClick={() => navigate('/register')}>免费开始研究</button>
              <button className="public-outline large" onClick={() => navigate('/login')}>登录账号</button>
            </div>
            <p className="hero-fine">回测结果仅用于研究，不代表未来收益，不构成投资建议。</p>
          </div>
          <RunPanel />
        </section>

        <section className="landing-band" aria-label="平台摘要">
          <div className="band-inner">
            {[['异步回测', '任务排队执行，结果完全可复现'], ['版本化数据', '每次回测锁定数据版本与复权方式'], ['QWeSDK', '中国 A 股量化研究标准开发套件'], ['结构化结果', '统一指标口径、交易明细与运行快照']].map(([title, desc], index) => (
              <div key={title} data-reveal style={{ '--reveal-delay': `${index * 60}ms` }}><b>{title}</b><span>{desc}</span></div>
            ))}
          </div>
        </section>

        <section id="templates" className="landing-section">
          <div className="section-heading" data-reveal>
            <div>
              <h2>策略模板</h2>
              <p>平台提供的策略模板，登录后可克隆并按需修改</p>
            </div>
            <button className="public-outline" onClick={() => navigate('/login')}>登录后查看全部</button>
          </div>
          <div className="template-table-wrap" data-reveal style={{ '--reveal-delay': '80ms' }}>
            <table>
              <thead>
                <tr>{['模板名称', '适用市场', '风险等级', '版本', '操作'].map((x) => <th key={x}>{x}</th>)}</tr>
              </thead>
              <tbody>
                {templates.map((t) => (
                  <tr key={t[0]} onClick={() => navigate('/login')}>
                    <td className="template-name">{t[0]}</td>
                    <td>A股</td>
                    <td><span className={`risk ${t[1] === '低' ? 'low' : 'medium'}`}>{t[1]}</span></td>
                    <td><code>{t[2]}</code></td>
                    <td><button className="link-button" onClick={(e) => { e.stopPropagation(); navigate('/login'); }}>登录后查看</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
            <p className="table-note">模板库需登录访问；各模板的历史表现请在登录后查看对应回测结果，以平台实际口径为准。</p>
          </div>
        </section>

        <section id="capabilities" className="landing-capabilities">
          <div className="capability-inner">
            <div className="capability-intro" data-reveal>
              <h2>为专业量化研究而设计</h2>
              <p>回测不是跑出一条曲线，而是留下一条能复查的路径。下面这些是平台默认替你保留的东西。</p>
            </div>
            <div className="capability-list">
              {capabilities.map(([title, desc], index) => (
                <article key={title} data-reveal style={{ '--reveal-delay': `${index * 70}ms` }}><h3>{title}</h3><p>{desc}</p></article>
              ))}
            </div>
          </div>
        </section>
      </main>

      <footer className="public-footer">
        <div className="footer-inner">
          <Brand />
          <span><a href="#templates">策略模板</a><a href="#capabilities">平台能力</a><Link to="/terms">服务条款</Link><Link to="/privacy">隐私政策</Link></span>
          <span>Helix 量化 © 2026</span>
        </div>
      </footer>
    </div>
  );
}
