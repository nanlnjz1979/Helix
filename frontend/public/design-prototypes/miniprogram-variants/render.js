/*
 * 三套小程序视觉方案的渲染器。
 *
 * 结构约定：每个方案由同一批画板函数生成，只有前缀（a-/b-/c-）不同，
 * 保证三套方案的「信息结构」完全一致，可以纯粹比较视觉气质。
 *
 * 布局实现说明：Skyline（微信小程序渲染引擎）不支持 grid、gap 不可用，
 * 因此所有多列布局都用 flex + margin / 绝对定位实现，可直接落到 WXML。
 */
(function () {
  'use strict';

  const D = window.mpData;
  const ICON = {
    work: 'M3 3h7v9H3zM14 3h7v5h-7zM14 12h7v9h-7zM3 16h7v5H3z',
    backtest: 'M3 20h18M6 20V11M11 20V6M16 20v-6M21 20V9',
    strategy: 'M8 6 3 12l5 6M16 6l5 6-5 6',
    bell: 'M18 8a6 6 0 1 0-12 0c0 7-3 8-3 8h18s-3-1-3-8M13.7 21a2 2 0 0 1-3.4 0',
    user: 'M12 8a4 4 0 1 0 0-8 4 4 0 0 0 0 8M4 21a8 8 0 0 1 16 0',
    chev: 'm9 6 6 6-6 6',
    back: 'm15 6-6 6 6 6',
    check: 'm5 13 4 4L19 7',
    warn: 'M12 3 2 20h20L12 3M12 10v4M12 17.5h.01',
    info: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 11v5M12 8h.01',
    doc: 'M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8l-5-5M14 3v5h5',
    credit: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 7v10M9.5 9.5h4a2 2 0 0 1 0 4h-4',
    swap: 'M4 8h13l-3-3M20 16H7l3 3',
    empty: 'M3 7h18v13H3zM3 11h18M8 7V4h8v3'
  };

  function svg(name, size, stroke) {
    return `<svg width="${size || 20}" height="${size || 20}" viewBox="0 0 24 24" fill="none"
      stroke="currentColor" stroke-width="${stroke || 1.8}" stroke-linecap="round" stroke-linejoin="round">
      <path d="${ICON[name] || ''}"/></svg>`;
  }

  /* ── 图表：三条线（策略 / 基准 / 回撤）手绘 SVG ─────────── */
  function chart(cfg) {
    const { prefix, width = 330, height = 96, series, dates, dark, showDrawdown, fillFull } = cfg;
    const pad = 6;

    const nav = series.equity.concat(series.benchmark);
    const nMin = Math.min.apply(null, nav);
    const nSpan = (Math.max.apply(null, nav) - nMin) || 1;

    const ddH = showDrawdown ? 26 : 0;
    const navH = height - ddH;

    const xOf = (i, n) => pad + (i / (n - 1)) * (width - pad * 2);
    const path = (pts) => pts.map((p, i) => (i ? 'L' : 'M') + p[0].toFixed(1) + ' ' + p[1].toFixed(1)).join(' ');

    const navPts = (vals) => vals.map((v, i) => [
      xOf(i, vals.length),
      pad + navH - ((v - nMin) / nSpan) * (navH - pad * 2)
    ]);

    const eq = navPts(series.equity);
    const bm = navPts(series.benchmark);
    const eqLine = path(eq);
    const baseY = (pad + navH).toFixed(1);
    // fillFull：渐变铺满整个绘图区宽度；否则只在首末数据点之间填充，
    // 末端会留下一条垂直硬边，读起来像渲染缺陷。
    const area = fillFull
      ? `${eqLine} L ${eq[eq.length - 1][0].toFixed(1)} ${baseY} L ${width} ${baseY} L 0 ${baseY} L ${eq[0][0].toFixed(1)} ${eq[0][1].toFixed(1)} Z`
      : `${eqLine} L ${eq[eq.length - 1][0].toFixed(1)} ${baseY} L ${eq[0][0].toFixed(1)} ${baseY} Z`;

    const eqC = dark ? '#4BA3F5' : '#1677FF';
    const bmC = dark ? '#6C7A85' : '#98A6B3';
    const ddC = dark ? '#F0483E' : '#CF1322';
    const gridC = dark ? '#1E282F' : '#EAECEF';
    const axisC = dark ? '#7D8C99' : '#6B737C';

    let ddSvg = '';
    if (showDrawdown) {
      const ddMin = Math.min.apply(null, series.drawdown);
      const ddTop = pad + navH + 8;
      const ddPts = series.drawdown.map((v, i) => [
        xOf(i, series.drawdown.length),
        ddTop + (v / (ddMin || -1)) * ddH
      ]);
      ddSvg = `<line x1="${pad}" y1="${(pad + navH).toFixed(1)}" x2="${width - pad}" y2="${(pad + navH).toFixed(1)}" stroke="${gridC}" stroke-width="1"/>
        <path d="${path(ddPts)}" fill="none" stroke="${ddC}" stroke-width="1.2" stroke-linejoin="round"/>`;
    }

    return `<div class="${prefix}-chart">
      <div class="c-pad">
        <svg viewBox="0 0 ${width} ${height}" width="100%" height="${height}" preserveAspectRatio="none">
          <defs><linearGradient id="g-${prefix}" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="${eqC}" stop-opacity="${dark ? 0.24 : 0.16}"/>
            <stop offset="100%" stop-color="${eqC}" stop-opacity="0"/>
          </linearGradient></defs>
          <path d="${area}" fill="url(#g-${prefix})"/>
          <path d="${path(bm)}" fill="none" stroke="${bmC}" stroke-width="1.2" stroke-linejoin="round" stroke-linecap="round"/>
          <path d="${eqLine}" fill="none" stroke="${eqC}" stroke-width="1.7" stroke-linejoin="round" stroke-linecap="round"/>
          ${ddSvg}
        </svg>
      </div>
      <div class="c-axis">${dates.map((d) => `<span>${d}</span>`).join('')}</div>
    </div>`;
  }

  /* 迷你曲线（无坐标轴，用于深色焦点区） */
  function miniChart(cfg) {
    const { values, width = 330, height = 56, color, fill } = cfg;
    const pad = 4;
    const min = Math.min.apply(null, values);
    const span = (Math.max.apply(null, values) - min) || 1;
    const pts = values.map((v, i) => [
      pad + (i / (values.length - 1)) * (width - pad * 2),
      height - pad - ((v - min) / span) * (height - pad * 2)
    ]);
    const line = pts.map((p, i) => (i ? 'L' : 'M') + p[0].toFixed(1) + ' ' + p[1].toFixed(1)).join(' ');
    const area = `${line} L ${pts[pts.length - 1][0].toFixed(1)} ${height - pad} L ${width} ${height - pad} L 0 ${height - pad} L ${pts[0][0].toFixed(1)} ${pts[0][1].toFixed(1)} Z`;
    const id = 'mg' + Math.round(values[0]);
    return `<svg viewBox="0 0 ${width} ${height}" width="100%" height="${height}" preserveAspectRatio="none">
      <defs><linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0%" stop-color="${color}" stop-opacity=".26"/>
        <stop offset="100%" stop-color="${color}" stop-opacity="0"/>
      </linearGradient></defs>
      <path d="${area}" fill="url(#${id})"/>
      <path d="${line}" fill="none" stroke="${color}" stroke-width="1.7" stroke-linejoin="round" stroke-linecap="round"/>
    </svg>`;
  }

  /* ── 通用片段 ─────────────────────────────────────────── */

  function statusBar(dark) {
    const fg = dark ? '#E4ECF2' : '#16181D';
    return `<div class="status-bar" style="color:${fg}">
      <span>9:41</span>
      <span class="sb-icons">
        <svg width="17" height="11" viewBox="0 0 17 11" fill="currentColor"><rect x="0" y="7" width="3" height="4" rx="1"/><rect x="4.5" y="5" width="3" height="6" rx="1"/><rect x="9" y="2.5" width="3" height="8.5" rx="1"/><rect x="13.5" y="0" width="3" height="11" rx="1" opacity=".35"/></svg>
        <svg width="16" height="11" viewBox="0 0 16 11" fill="currentColor"><path d="M8 10.2 1.2 4.6a9.7 9.7 0 0 1 13.6 0L8 10.2Z"/></svg>
        <svg width="25" height="12" viewBox="0 0 25 12" fill="none"><rect x=".5" y=".5" width="21" height="11" rx="3" stroke="currentColor" opacity=".4"/><rect x="2" y="2" width="16" height="8" rx="1.6" fill="currentColor"/><path d="M23 4.2v3.6a2 2 0 0 0 0-3.6Z" fill="currentColor" opacity=".4"/></svg>
      </span>
    </div>`;
  }

  const TABS = [
    { k: 'work', l: '工作台', i: 'work' },
    { k: 'backtest', l: '回测', i: 'backtest' },
    { k: 'strategy', l: '策略', i: 'strategy' },
    { k: 'notify', l: '通知', i: 'bell' },
    { k: 'me', l: '我的', i: 'user' }
  ];

  function tabs(prefix, active) {
    return `<nav class="${prefix}-tabs" aria-label="底部导航">
      ${TABS.map((t) => `<button class="${t.k === active ? 'on' : ''}" data-tab="${t.k}">
        <span class="tb-ico">${svg(t.i, 20)}</span><span>${t.l}</span></button>`).join('')}
    </nav>`;
  }

  function navBar(prefix, title, opts) {
    const o = opts || {};
    const back = o.back ? `<span class="n-back">${svg('back', 20)}</span>` : '';
    const right = o.right ? `<span class="n-right">${o.right}</span>` : '';
    return `<div class="${prefix}-nav">${back}<span class="n-title">${title}</span>${right}</div>`;
  }

  /* ── A 方案 · 专业金融终端 ────────────────────────────── */

  const A = {
    work() {
      const runs = D.runs.slice(0, 2).map((r) => {
        const cls = r.status === 'running' ? 'run' : r.status === 'queued' ? 'queue' : r.status === 'succeeded' ? 'ok' : 'fail';
        const mark = r.status === 'running' ? 'RUN' : r.status === 'queued' ? 'WAIT' : r.status === 'succeeded' ? 'DONE' : 'FAIL';
        return `<div class="a-task ${cls}">
          <div class="t-main">
            <div class="t-name">${r.name} · ${r.ver}</div>
            <div class="t-meta">${r.id} · ${r.stage}</div>
            ${r.status === 'running' ? `<div class="a-bar"><i style="width:${r.progress}%"></i></div>` : ''}
          </div>
          <div class="t-right">
            <span class="t-state" style="color:${cls === 'run' ? '#4BA3F5' : cls === 'queue' ? '#E0A32E' : cls === 'ok' ? '#2FA96B' : '#F0483E'}">${mark}</span>
            <span class="t-val">${r.elapsed}</span>
          </div>
        </div>`;
      }).join('');

      const recent = D.runs.slice(2, 4).map((r) => `
        <div class="a-task ${r.status === 'succeeded' ? 'ok' : 'fail'}">
          <div class="t-main">
            <div class="t-name">${r.name} · ${r.ver}</div>
            <div class="t-meta">${r.id}${r.err ? ' · ' + r.err : ''}</div>
          </div>
          <div class="t-right">
            <span class="t-state" style="color:${r.status === 'succeeded' ? '#2FA96B' : '#F0483E'}">${r.statusLabel}</span>
            <span class="t-val ${r.ret ? 'a-up' : ''}">${r.ret || r.elapsed}</span>
          </div>
        </div>`).join('');

      return `
      <div class="a-ticker">
        <span class="tick"><b>IF300</b><i class="up">+0.42%</i></span>
        <span class="tick"><b>IF500</b><i class="dn">-0.18%</i></span>
        <span class="tick"><b>模拟账户</b><i class="up">+2.76%</i></span>
        <span class="live">LIVE</span>
      </div>
      <div class="a-body">
        <div class="a-sec">
          <div class="a-quote">
            <span class="q-label">模拟总资产</span>
            <span class="q-value">¥10,276,400</span>
            <span class="q-delta a-up">+276,400 / +2.76%</span>
          </div>
          <div class="a-stats">
            <div class="a-stat"><div class="s-label">可用余额</div><div class="s-value">¥7,119,980</div></div>
            <div class="a-stat"><div class="s-label">已实现盈亏</div><div class="s-value a-up">+119,980</div></div>
            <div class="a-stat"><div class="s-label">浮动盈亏</div><div class="s-value a-up">+156,420</div></div>
          </div>
        </div>

        <div class="a-sec">
          <div class="a-sechead"><h3>进行中任务</h3><span class="meta">2 RUNNING</span></div>
          ${runs}
        </div>

        <div class="a-sec">
          <div class="a-sechead"><h3>模拟实盘会话</h3><span class="meta">2 SESSIONS</span></div>
          ${D.sessions.map((s) => `
            <div class="a-task ${s.status === 'RUNNING' ? 'run' : 'queue'}">
              <div class="t-main">
                <div class="t-name">${s.name} · ${s.ver}</div>
                <div class="t-meta">${s.id} · ${s.start} → ${s.asof}</div>
              </div>
              <div class="t-right">
                <span class="t-state" style="color:${s.status === 'RUNNING' ? '#4BA3F5' : '#E0A32E'}">${s.statusLabel}</span>
                <span class="t-val ${s.ret.startsWith('+') ? 'a-up' : ''}">${s.ret}</span>
              </div>
            </div>`).join('')}
        </div>

        <div class="a-sec">
          <div class="a-sechead"><h3>最近完成</h3><span class="meta">2 JOBS</span></div>
          ${recent}
        </div>

        <div class="a-sec">
          <div class="a-sechead"><h3>账户权益</h3><span class="meta">7D</span></div>
          <div class="a-chart">
            <svg viewBox="0 0 330 76" width="100%" height="76" preserveAspectRatio="none">
              <path d="M6 68 L52 64 L98 60 L144 62 L190 58 L236 54 L282 50 L324 46" fill="none" stroke="#4BA3F5" stroke-width="1.7" stroke-linejoin="round"/>
              <path d="M6 70 L52 69 L98 67 L144 66 L190 66 L236 65 L282 64 L324 63" fill="none" stroke="#6C7A85" stroke-width="1.2"/>
            </svg>
            <div class="c-axis"><span>09-02</span><span>09-16</span><span>09-30</span><span>10-14</span><span>10-28</span><span>11-11</span><span>11-14</span></div>
          </div>
          <div class="a-legend">
            <span><i style="background:#4BA3F5"></i>账户总资产</span>
            <span><i style="background:#6C7A85"></i>基准</span>
          </div>
        </div>

        <div class="a-sec">
          <div class="a-note"><span>数据质量</span><div>A 股日线 2026.11 缺少近 3 个交易日完整数据，影响 2 个进行中的回测。</div></div>
        </div>
      </div>`;
    },

    result() {
      const m = D.result.metrics;
      return `
      <div class="a-body">
        <div class="a-sec">
          <div class="a-sechead"><h3>${D.result.name} · ${D.result.ver}</h3><span class="meta">${D.result.runId}</span></div>
          <div class="a-quote">
            <span class="q-label">总收益</span>
            <span class="q-value a-up">+12.68%</span>
            <span class="q-delta a-up">超额 +10.74%</span>
          </div>
          <div class="a-stats">
            ${m.slice(1).map((x) => `<div class="a-stat"><div class="s-label">${x.l}</div><div class="s-value ${x.t === 'up' ? 'a-up' : x.t === 'down' ? 'a-down' : ''}">${x.v}</div></div>`).join('')}
          </div>
        </div>

        <div class="a-sec">
          <div class="a-sechead"><h3>净值 / 基准 / 回撤</h3><span class="meta">${D.result.range}</span></div>
          <div class="a-chart">
            ${chart({ prefix: 'a', series: D.series, dates: D.series.dates, dark: true, showDrawdown: true, height: 120 })}
          </div>
          <div class="a-legend">
            <span><i style="background:#4BA3F5"></i>策略净值</span>
            <span><i style="background:#6C7A85"></i>基准</span>
            <span><i style="background:#F0483E"></i>回撤</span>
          </div>
        </div>

        <div class="a-sec">
          <div class="a-sechead"><h3>成交明细</h3><span class="meta">前 10 笔 · 共 284</span></div>
          <table class="a-dt">
            <thead><tr><th>日期</th><th>标的</th><th>方向</th><th class="num">盈亏</th></tr></thead>
            <tbody>
              ${D.result.trades.map((t) => `<tr>
                <td style="font-family:var(--mono);font-size:11px;color:#8B9AA6">${t[0]}</td>
                <td class="sym">${t[1]}</td>
                <td style="color:#DCE6EC">${t[2]}</td>
                <td class="num ${t[3].startsWith('+') ? 'a-up' : t[3].startsWith('-') ? 'a-down' : ''}"${t[3] === '--' ? ' style="color:#7D8C99"' : ''}>${t[3]}</td>
              </tr>`).join('')}
            </tbody>
          </table>
        </div>

        <div class="a-sec">
          <div class="a-sechead"><h3>风控告警</h3><span class="meta">2 EVENTS</span></div>
          ${D.result.alerts.map((a) => `<div class="a-note ${a.lv === 'severe' ? 'err' : ''}">
            <span>${a.lv === 'severe' ? 'CRIT' : 'WARN'}</span><div><b>${a.t}</b><br />${a.d}</div></div>`).join('')}
        </div>

        <div class="a-sec">
          <div class="a-btnrow">
            <button class="a-btn ghost">导出报告</button>
            <button class="a-btn primary">在 Web 查看完整分析</button>
          </div>
        </div>
      </div>`;
    }
  };

  /* ── B 方案 · 浅色专业工作台 ──────────────────────────── */

  const B = {
    work() {
      const items = D.runs.slice(0, 2).map((r) => `
        <div class="b-item">
          <div class="b-item-head">
            <div>
              <div class="b-item-title">${r.name} · ${r.ver}</div>
              <div class="b-item-sub">${r.id} · ${r.stage}</div>
            </div>
            <div class="b-item-right">
              <span class="b-state ${r.status === 'running' ? 'run' : 'queue'}"><i></i>${r.statusLabel}</span>
            </div>
          </div>
          ${r.status === 'running' ? `<div class="b-bar"><i style="width:${r.progress}%"></i></div>
          <div class="b-item-sub" style="margin-top:7px">已耗时 ${r.elapsed} · 进度 ${r.progress}%</div>` : ''}
        </div>`).join('');

      const recent = D.runs.slice(2, 4).map((r) => `
        <div class="b-item">
          <div class="b-item-head">
            <div>
              <div class="b-item-title">${r.name} · ${r.ver}</div>
              <div class="b-item-sub">${r.id}${r.err ? ' · ' + r.err : ''}</div>
            </div>
            <div class="b-item-right">
              ${r.ret ? `<div class="b-item-val b-up">${r.ret}</div><div class="b-item-sub">回撤 ${r.dd}</div>`
                       : `<span class="b-state fail"><i></i>${r.statusLabel}</span>`}
            </div>
          </div>
        </div>`).join('');

      return `
      <div class="b-sec">
        <div class="b-sechead"><h3>模拟资金账户</h3><span class="meta">模拟实盘 · 虚拟资金</span></div>
        <div class="b-lead">
          <span class="l-val">¥10,276,400</span>
          <span class="l-unit"></span>
          <span class="l-note b-up">+2.76%</span>
        </div>
        <p class="b-sub">总盈亏 +¥276,400 · 今日额度 3/10 次 · 并发 1/2</p>
        <div class="b-metrics">
          <div class="b-metric"><div class="m-label">可用余额</div><div class="m-val">¥712.0 万</div><div class="m-foot">未分配</div></div>
          <div class="b-metric"><div class="m-label">已实现盈亏</div><div class="m-val b-up">+¥12.0 万</div><div class="m-foot">已停止会话</div></div>
          <div class="b-metric"><div class="m-label">浮动盈亏</div><div class="m-val b-up">+¥15.6 万</div><div class="m-foot">进行中会话</div></div>
        </div>
      </div>

      <div class="b-sec">
        <div class="b-sechead"><h3>账户权益</h3><span class="meta">近 7 个推进日</span></div>
        <div class="b-chart">
          ${chart({ prefix: 'b', series: { equity: D.accountEquity.total, benchmark: D.accountEquity.benchmark, drawdown: D.series.drawdown }, dates: D.accountEquity.dates, dark: false, showDrawdown: false, height: 100, fillFull: true })}
          <div class="c-axis"></div>
        </div>
        <div class="b-legend">
          <span><i style="background:#1677FF"></i>账户总资产</span>
          <span><i style="background:#98A6B3"></i>基准</span>
        </div>
      </div>

      <div class="b-sec">
        <div class="b-sechead"><h3>进行中的回测</h3><span class="link">全部回测 ›</span></div>
        <div class="b-list">${items}</div>
      </div>

      <div class="b-sec">
        <div class="b-sechead"><h3>最近完成</h3><span class="link">查看全部 ›</span></div>
        <div class="b-list">${recent}</div>
      </div>

      <div class="b-sec">
        <div class="b-note"><b>数据提醒</b>　A 股日线 2026.11 缺少近 3 个交易日完整数据，影响 2 个进行中的回测。</div>
      </div>

      <div class="b-sec">
        <div class="b-btnrow">
          <button class="b-btn ghost">浏览模板库</button>
          <button class="b-btn primary">发起标准回测</button>
        </div>
      </div>`;
    },

    result() {
      const m = D.result.metrics;
      return `
      <div class="b-sec">
        <div class="b-sechead"><h3>${D.result.name} · ${D.result.ver}</h3><span class="meta">${D.result.runId}</span></div>
        <div class="b-lead">
          <span class="l-val b-up">+12.68%</span>
          <span class="l-note b-up">+¥126,800</span>
        </div>
        <p class="b-sub">${D.result.range} · 后复权 · 沪深300 基准 · 已验证</p>
        <div class="b-metrics">
          ${m.slice(1, 4).map((x) => `<div class="b-metric"><div class="m-label">${x.l}</div><div class="m-val ${x.t === 'up' ? 'b-up' : x.t === 'down' ? 'b-down' : ''}">${x.v}</div><div class="m-foot">${x.f}</div></div>`).join('')}
          ${m.slice(4).map((x) => `<div class="b-metric"><div class="m-label">${x.l}</div><div class="m-val ${x.t === 'up' ? 'b-up' : x.t === 'down' ? 'b-down' : ''}">${x.v}</div><div class="m-foot">${x.f}</div></div>`).join('')}
        </div>
      </div>

      <div class="b-sec">
        <div class="b-sechead"><h3>净值与回撤</h3><span class="meta">策略 vs 基准</span></div>
        <div class="b-chart">
          ${chart({ prefix: 'b', series: D.series, dates: D.series.dates, dark: false, showDrawdown: true, height: 132, fillFull: true })}
        </div>
        <div class="b-legend">
          <span><i style="background:#1677FF"></i>策略净值</span>
          <span><i style="background:#98A6B3"></i>基准</span>
          <span><i style="background:#CF1322"></i>回撤</span>
        </div>
      </div>

      <div class="b-sec">
        <div class="b-sechead"><h3>前 10 笔交易</h3><span class="link">完整明细 ›</span></div>
        <table class="b-table">
          <thead><tr><th>日期</th><th>标的</th><th>方向</th><th class="num">盈亏</th></tr></thead>
          <tbody>
            ${D.result.trades.map((t) => `<tr>
              <td style="font-family:var(--mono);font-size:11.5px;color:#6B737C">${t[0]}</td>
              <td class="sym">${t[1]}</td>
              <td style="font-weight:600">${t[2]}</td>
              <td class="num ${t[3].startsWith('+') ? 'b-up' : t[3].startsWith('-') ? 'b-down' : ''}"${t[3] === '--' ? ' style="color:#6B737C"' : ''}>${t[3]}</td>
            </tr>`).join('')}
          </tbody>
        </table>
      </div>

      <div class="b-sec">
        <div class="b-sechead"><h3>风控告警</h3><span class="meta">2 条</span></div>
        ${D.result.alerts.map((a) => `<div class="b-note ${a.lv === 'severe' ? 'err' : ''}" style="margin-bottom:8px">
          <b>${a.t}</b><br />${a.d}</div>`).join('')}
      </div>

      <div class="b-sec">
        <button class="b-btn primary" style="width:100%">在 Web 查看完整分析</button>
      </div>`;
    }
  };

  /* ── C 方案 · 混合 ────────────────────────────────────── */

  const C = {
    work() {
      const items = D.runs.slice(0, 2).map((r) => `
        <div class="c-item">
          <div class="c-item-head">
            <div>
              <div class="c-item-title">${r.name} · ${r.ver}</div>
              <div class="c-item-sub">${r.id} · ${r.stage}</div>
            </div>
            <div class="c-item-right">
              <span class="c-state ${r.status === 'running' ? 'run' : 'queue'}"><i></i>${r.statusLabel}</span>
            </div>
          </div>
          ${r.status === 'running' ? `<div class="c-bar"><i style="width:${r.progress}%"></i></div>
          <div class="c-item-sub" style="margin-top:7px">已耗时 ${r.elapsed} · 进度 ${r.progress}%</div>` : ''}
        </div>`).join('');

      const recent = D.runs.slice(2, 4).map((r) => `
        <div class="c-item">
          <div class="c-item-head">
            <div>
              <div class="c-item-title">${r.name} · ${r.ver}</div>
              <div class="c-item-sub">${r.id}${r.err ? ' · ' + r.err : ''}</div>
            </div>
            <div class="c-item-right">
              ${r.ret ? `<div class="c-item-val c-up">${r.ret}</div><div class="c-item-sub">回撤 ${r.dd}</div>`
                       : `<span class="c-state fail"><i></i>${r.statusLabel}</span>`}
            </div>
          </div>
        </div>`).join('');

      return `
      <div class="c-hero">
        <div class="h-label">模拟资金账户总资产</div>
        <div class="h-lead">
          <span class="h-val">¥10,276,400</span>
          <span class="h-delta"><small>总收益率</small><span style="color:#F0483E">+2.76%</span></span>
        </div>
        <div class="h-chart">
          ${miniChart({ values: D.accountEquity.total, color: '#4BA3F5', height: 58 })}
          <div class="c-axis"><span>09-02</span><span>09-16</span><span>09-30</span><span>10-14</span><span>10-28</span><span>11-11</span><span>11-14</span></div>
        </div>
        <div class="h-metrics">
          <div class="h-metric"><div class="m-label">可用余额</div><div class="m-val">¥712.0 万</div></div>
          <div class="h-metric"><div class="m-label">已实现</div><div class="m-val up">+¥12.0 万</div></div>
          <div class="h-metric"><div class="m-label">浮动盈亏</div><div class="m-val up">+¥15.6 万</div></div>
        </div>
      </div>

      <div class="c-sec">
        <div class="c-sechead"><h3>进行中的回测</h3><span class="link">全部回测 ›</span></div>
        <div class="c-list">${items}</div>
      </div>

      <div class="c-sec">
        <div class="c-sechead"><h3>最近完成</h3><span class="link">查看全部 ›</span></div>
        <div class="c-list">${recent}</div>
      </div>

      <div class="c-sec">
        <div class="c-sechead"><h3>模拟实盘会话</h3><span class="meta">2 个</span></div>
        <div class="c-list">
          ${D.sessions.map((s) => `
            <div class="c-item">
              <div class="c-item-head">
                <div>
                  <div class="c-item-title">${s.name} · ${s.ver}</div>
                  <div class="c-item-sub">${s.start} → ${s.asof} · ${s.trades} 笔成交</div>
                </div>
                <div class="c-item-right">
                  <div class="c-item-val ${s.ret.startsWith('+') ? 'c-up' : ''}">${s.ret}</div>
                  <div class="c-item-sub">总资产 ¥${(s.value / 10000).toFixed(1)} 万</div>
                </div>
              </div>
            </div>`).join('')}
        </div>
      </div>

      <div class="c-sec">
        <div class="c-note"><b>数据提醒</b>　A 股日线 2026.11 缺少近 3 个交易日完整数据，影响 2 个进行中的回测。</div>
      </div>

      <div class="c-sec">
        <div class="c-btnrow">
          <button class="c-btn ghost">浏览模板库</button>
          <button class="c-btn primary">发起标准回测</button>
        </div>
      </div>`;
    },

    result() {
      const m = D.result.metrics;
      return `
      <div class="c-hero">
        <div class="h-label">${D.result.name} · ${D.result.ver}</div>
        <div class="h-lead">
          <span class="h-val">+12.68%</span>
          <span class="h-delta"><small>总盈亏</small><span style="color:#F0483E">+¥126,800</span></span>
        </div>
        <div class="h-chart">
          ${miniChart({ values: D.series.equity, color: '#4BA3F5', height: 58 })}
          <div class="c-axis">${D.series.dates.map((d) => `<span>${d}</span>`).join('')}</div>
        </div>
        <div class="h-metrics">
          <div class="h-metric"><div class="m-label">最大回撤</div><div class="m-val down">-5.21%</div></div>
          <div class="h-metric"><div class="m-label">夏普比率</div><div class="m-val">0.86</div></div>
          <div class="h-metric"><div class="m-label">交易笔数</div><div class="m-val">284</div></div>
        </div>
      </div>

      <div class="c-sec">
        <div class="c-sechead"><h3>净值与回撤</h3><span class="meta">${D.result.range}</span></div>
        <div class="c-chart">
          ${chart({ prefix: 'c', series: D.series, dates: D.series.dates, dark: false, showDrawdown: true, height: 132, fillFull: true })}
        </div>
        <div class="c-legend">
          <span><i style="background:#1677FF"></i>策略净值</span>
          <span><i style="background:#98A6B3"></i>基准</span>
          <span><i style="background:#CF1322"></i>回撤</span>
        </div>
      </div>

      <div class="c-sec">
        <div class="c-sechead"><h3>前 10 笔交易</h3><span class="link">完整明细 ›</span></div>
        <table class="c-table">
          <thead><tr><th>日期</th><th>标的</th><th>方向</th><th class="num">盈亏</th></tr></thead>
          <tbody>
            ${D.result.trades.map((t) => `<tr>
              <td style="font-family:var(--mono);font-size:11.5px;color:#6B737C">${t[0]}</td>
              <td class="sym">${t[1]}</td>
              <td style="font-weight:600">${t[2]}</td>
              <td class="num ${t[3].startsWith('+') ? 'c-up' : t[3].startsWith('-') ? 'c-down' : ''}"${t[3] === '--' ? ' style="color:#6B737C"' : ''}>${t[3]}</td>
            </tr>`).join('')}
          </tbody>
        </table>
      </div>

      <div class="c-sec">
        <div class="c-sechead"><h3>风控告警</h3><span class="meta">2 条</span></div>
        ${D.result.alerts.map((a) => `<div class="c-note ${a.lv === 'severe' ? 'err' : ''}" style="margin-bottom:8px">
          <b>${a.t}</b><br />${a.d}</div>`).join('')}
      </div>

      <div class="c-sec">
        <button class="c-btn primary" style="width:100%">在 Web 查看完整分析</button>
      </div>`;
    }
  };

  /* ── 设备外壳 ─────────────────────────────────────────── */

  function device(prefix, dark, inner) {
    const p = prefix;
    return `<div class="device">
      ${statusBar(dark)}
      ${inner}
    </div>`;
  }

  /* ── 组装 ─────────────────────────────────────────────── */

  const VARIANTS = {
    a: {
      key: 'a', name: '专业金融终端', dark: true,
      desc: '深色终端。等宽字体数字、密集信息排布、图表占据主视觉。状态用颜色字符标记，界面几乎不用卡片，靠细线分区。',
      css: 'a-terminal.css',
      render: {
        work: (p) => device(p, true, `<div class="a-page">${A.work()}</div>` + tabs(p, 'work')),
        result: (p) => device(p, true, navBar(p, '结果摘要', { back: true }) + `<div class="a-page">${A.result()}</div>`)
      }
    },
    b: {
      key: 'b', name: '浅色专业工作台', dark: false,
      desc: '浅色。几乎不用卡片，靠留白和字重建立层级，hairline 分隔。图表手绘 SVG，选中态用实心色块。',
      css: 'b-light.css',
      render: {
        work: (p) => device(p, false, `<div class="b-page">${B.work()}</div>` + tabs(p, 'work')),
        result: (p) => device(p, false, navBar(p, '结果摘要', { back: true }) + `<div class="b-page">${B.result()}</div>`)
      }
    },
    c: {
      key: 'c', name: '混合：深色数据区 + 浅色列表', dark: false,
      desc: '顶部一块深色区域承载资产与收益（唯一焦点），下方回浅色列表。层次鲜明，收益数字最突出。',
      css: 'c-hybrid.css',
      render: {
        work: (p) => device(p, false, `<div class="c-page">${C.work()}</div>` + tabs(p, 'work')),
        result: (p) => device(p, false, navBar(p, '结果摘要', { back: true }) + `<div class="c-page">${C.result()}</div>`)
      }
    }
  };

  const PAGES = [
    { k: 'work', label: '工作台' },
    { k: 'result', label: '结果摘要' }
  ];

  function renderStage(variantKey, pageKey) {
    const v = VARIANTS[variantKey];
    const p = v.key;
    const host = document.getElementById('stage');
    host.innerHTML = `<div class="device-wrap">${v.render[pageKey](p)}</div>`;
    document.getElementById('stage-title').textContent = `${v.name} · ${PAGES.find((x) => x.k === pageKey).label}`;
    document.getElementById('stage-desc').textContent = v.desc;

    const wrap = host.querySelector('.device-wrap');
    const dev = host.querySelector('.device');
    if (dev) dev.classList.add('v-' + v.key);

    // Tab 点击切换到对应画板（若存在）
    host.querySelectorAll('[data-tab]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const target = PAGES.find((x) => x.k === btn.dataset.tab);
        if (target) { state.page = target.k; renderAll(); }
      });
    });
    void wrap;
  }

  const state = { variant: 'a', page: 'work' };

  function renderAll() {
    document.querySelectorAll('[data-variant]').forEach((el) => {
      el.classList.toggle('on', el.dataset.variant === state.variant);
    });
    document.querySelectorAll('[data-page]').forEach((el) => {
      el.classList.toggle('on', el.dataset.page === state.page);
    });
    renderStage(state.variant, state.page);
  }

  /* ── 全景 ─────────────────────────────────────────────── */

  function gallery() {
    const host = document.getElementById('gallery');
    host.hidden = false;
    host.innerHTML = `
      <div class="gallery-head">
        <h2>三套视觉方案并排对比</h2>
        <p>信息结构完全相同（同一份数据、同一批画板），只有视觉气质不同。</p>
        <button class="g-close" data-action="close">返回单方案</button>
      </div>
      <div class="gallery-grid">
        ${Object.keys(VARIANTS).map((k) => {
          const v = VARIANTS[k];
          return `<div class="g-col">
            <div class="g-title"><b>${v.name}</b><span>${k.toUpperCase()}</span></div>
            <div class="g-desc">${v.desc}</div>
            ${PAGES.map((pg) => `<div class="g-item">
              <div class="g-cap">${pg.label}</div>
              <div class="device-wrap small">${v.render[pg.k](v.key)}</div>
            </div>`).join('')}
          </div>`;
        }).join('')}
      </div>`;
    host.querySelector('[data-action="close"]').addEventListener('click', () => {
      host.hidden = true; host.innerHTML = '';
    });
  }

  /* ── 启动 ─────────────────────────────────────────────── */

  document.querySelectorAll('[data-variant]').forEach((el) => {
    el.addEventListener('click', () => { state.variant = el.dataset.variant; renderAll(); });
  });
  document.querySelectorAll('[data-page]').forEach((el) => {
    el.addEventListener('click', () => { state.page = el.dataset.page; renderAll(); });
  });
  document.querySelector('[data-action="gallery"]').addEventListener('click', gallery);

  renderAll();
})();
