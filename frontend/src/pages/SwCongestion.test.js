import React from 'react';
import fs from 'fs';
import path from 'path';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import '@testing-library/jest-dom';
import SwCongestion from './SwCongestion';
import { typedCongestionClient } from '../services/typedHelixApi';

jest.setTimeout(20000);

jest.mock('../services/typedHelixApi', () => ({
  typedCongestionClient: {
    getSwCongestion: jest.fn(),
    getSwCycle: jest.fn(),
    getSwConstituents: jest.fn(),
    getSwCandidates: jest.fn(),
    getSwConstituentDaily: jest.fn()
  }
}));

jest.mock('../theme/useThemePreference', () => () => ({ theme: 'light' }));

const MATRIX = {
  coverageStart: '2010-01-04',
  coverageEnd: '2026-11-13',
  dates: ['2026-11-12', '2026-11-13'],
  levels: {
    '1': [{
      code: 'L1:传媒', name: '传媒', level: '1', parent: '', constituentCount: 129,
      latestTurnoverRate: 0.0736, latestAmountRatio: 5.057,
      latestTurnoverRateFQuantile: 97.35, latestAmountCongestionQuantile: 89.09,
      series: {
        turnoverRateFQuantile: [[0, 91.42], [1, 97.35]],
        amountCongestionQuantile: [[0, 84.17], [1, 89.09]]
      }
    }, {
      code: 'L1:银行', name: '银行', level: '1', parent: '', constituentCount: 120,
      latestTurnoverRate: 0.02, latestAmountRatio: 1.2,
      latestTurnoverRateFQuantile: 30.1, latestAmountCongestionQuantile: 40.2,
      series: {
        turnoverRateFQuantile: [[0, 28.0], [1, 30.1]],
        amountCongestionQuantile: [[0, 41.0], [1, 40.2]]
      }
    }],
    '2': [{
      code: 'L2:801766.SI', name: '影视院线', level: '2', parent: '传媒', constituentCount: 19,
      latestTurnoverRate: 0.1193, latestAmountRatio: 1.204,
      latestTurnoverRateFQuantile: 99.74, latestAmountCongestionQuantile: 94.96,
      series: {
        turnoverRateFQuantile: [[0, 97.11], [1, 99.74]],
        amountCongestionQuantile: [[0, 92.38], [1, 94.96]]
      }
    }]
  }
};

const CYCLE = {
  coverageEnd: '2026-11-18',
  dates: ['2026-11-17', '2026-11-18'],
  levels: {
    '1': [{
      name: '传媒', indexCode: '801760', date: '2026-11-18',
      phase: '退潮', congestion: 79.22,
      momentum20: -5.27, return5: -12.47, return20: -5.27,
      phaseSeries: [[0, '主升'], [1, '退潮']],
      congestionSeries: [[0, 80.1], [1, 79.22]]
    }, {
      name: '家用电器', indexCode: '801110', date: '2026-11-18',
      phase: '主升', congestion: 89.78,
      momentum20: 6.89, return5: 2.57, return20: 6.89,
      phaseSeries: [[0, '启动'], [1, '主升']],
      congestionSeries: [[0, 85.4], [1, 89.78]]
    }],
    '2': [{
      name: '影视院线', indexCode: '801766', date: '2026-11-18',
      phase: '启动', congestion: 62.18,
      momentum20: 4.87, return5: 2.05, return20: 4.87,
      phaseSeries: [[0, '预热'], [1, '启动']],
      congestionSeries: [[0, 58.4], [1, 62.18]]
    }]
  }
};

const CONSTITUENTS = {
  date: '2026-11-20',
  level: '1',
  industry: '传媒',
  parent: '',
  constituentCount: 94,
  quotedCount: 93,
  summary: {
    up: 40,
    down: 50,
    flat: 3,
    noQuote: 1,
    medianPct1d: -0.82,
    avgPct1d: -0.65,
    amount: 412.36,
    distribution: [
      { label: '≤ -9%', min: null, max: -9.0, count: 2 },
      { label: '-9% ~ -5%', min: -9.0, max: -5.0, count: 8 },
      { label: '-5% ~ 0', min: -5.0, max: 0.0, count: 40 },
      { label: '0 ~ 5%', min: 0.0, max: 5.0, count: 36 },
      { label: '≥ 5%', min: 5.0, max: null, count: 7 }
    ]
  },
  stocks: [
    {
      code: '002638', name: '勤上股份', close: 4.48, amount: 3.41,
      pct1d: 8.21, pct5d: 12.4, pct20d: 30.1
    },
    {
      code: '000016', name: '深康佳A', close: null, amount: null,
      pct1d: null, pct5d: null, pct20d: null
    }
  ]
};

beforeEach(() => {
  typedCongestionClient.getSwCongestion.mockReset();
  typedCongestionClient.getSwCongestion.mockResolvedValue(MATRIX);
  typedCongestionClient.getSwCycle.mockReset();
  typedCongestionClient.getSwCycle.mockResolvedValue(CYCLE);
  typedCongestionClient.getSwConstituents.mockReset();
  typedCongestionClient.getSwConstituents.mockResolvedValue(CONSTITUENTS);
  typedCongestionClient.getSwCandidates.mockReset();
  typedCongestionClient.getSwCandidates.mockResolvedValue({
    asOf: '2026-11-20',
    industries: [{ name: '半导体', indexCode: '801702', phase: '预热', congestion: 30.2, momentum20: 4.1 }],
    stocks: [{
      code: '300308', name: '中际旭创', industry: '半导体', industryCode: '801702',
      industryPhase: '预热', industryCongestion: 30.2, return20: 6.2,
      relStrength: -1.8, selfTurnoverQuantile: 38.0, singleDayShare: 0.2,
      amount20: 1800000000, roe: 0.12, operatingCashFlow: 100000000,
      rules: { notCrowded: true, moderateGain: true, fundamental: true, relStrong: false },
      overheated: false, group: 'notCrowded'
    }],
    summary: {
      industryCount: 1, studyIndustryCount: 1,
      candidateCount: 1, overheatedCount: 0, returnedCount: 1
    },
    thresholds: {
      selfQuantileMax: 70, relStrengthMin: 15, singleDayShareMax: 0.4,
      enableNotCrowded: true, enableModerateGain: true,
      enableFundamental: false, enableRelStrong: false
    }
  });
  typedCongestionClient.getSwConstituentDaily.mockReset();
});

function installAnimationFrameMock() {
  let nextId = 0;
  const callbacks = new Map();
  const originalRequest = global.requestAnimationFrame;
  const originalCancel = global.cancelAnimationFrame;
  const request = jest.fn((callback) => {
    nextId += 1;
    callbacks.set(nextId, callback);
    return nextId;
  });
  const cancel = jest.fn((id) => callbacks.delete(id));

  global.requestAnimationFrame = request;
  global.cancelAnimationFrame = cancel;

  return {
    request,
    cancel,
    pendingCount: () => callbacks.size,
    runFrame(timestamp) {
      const pending = Array.from(callbacks.values());
      callbacks.clear();
      act(() => pending.forEach((callback) => callback(timestamp)));
    },
    restore() {
      global.requestAnimationFrame = originalRequest;
      global.cancelAnimationFrame = originalCancel;
    }
  };
}

describe('申万行业热度扫描页面', () => {
  it('渲染热力图并在格子里显示分位数字', async () => {
    const { container } = render(<SwCongestion />);

    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());
    await waitFor(() => expect(container.querySelectorAll('.sw-congestion-cell').length).toBeGreaterThan(0));

    // 每个格子都带分位数字：传媒行第一格是 91
    const cells = container.querySelectorAll('.sw-congestion-cell');
    expect(cells[0].textContent).toBe('91');

    // 一级行业按当日分位降序：传媒(97) 在 银行(30) 之前
    const names = Array.from(container.querySelectorAll('.sw-congestion-name-cell'))
      .map((node) => node.textContent.trim());
    expect(names[1]).toBe('传媒');
    expect(names[2]).toBe('银行');
  });

  it('显示最拥挤行业与极端拥挤行业数', async () => {
    const { container } = render(<SwCongestion />);

    await waitFor(() => expect(screen.getByText('最拥挤行业')).toBeInTheDocument());
    // 分位 >= 80 的只有传媒(97.35)
    const stats = container.querySelectorAll('.sw-congestion-stats .ant-statistic');
    expect(stats).toHaveLength(3);
    expect(stats[0].textContent).toContain('传媒');
    expect(stats[1].textContent).toContain('1');
    expect(stats[1].textContent).toContain('/ 2');
  });

  it('图例覆盖低到高的全部六个颜色档', async () => {
    const { container } = render(<SwCongestion />);

    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());
    const swatches = Array.from(container.querySelectorAll('.sw-congestion-swatch'));
    const backgrounds = swatches.map((node) => node.style.background);
    expect(backgrounds).toEqual([
      'rgb(233, 240, 248)',
      'rgb(198, 219, 241)',
      'rgb(245, 240, 210)',
      'rgb(246, 196, 137)',
      'rgb(239, 138, 110)',
      'rgb(209, 65, 55)'
    ]);
  });

  it('显示申万层级单选按钮并默认选中一级', async () => {
    const { container } = render(<SwCongestion />);

    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const levelGroup = screen.getByRole('radiogroup', { name: '行业层级' });
    expect(within(levelGroup).getByRole('radio', { name: '申万1级' })).toBeChecked();
    expect(within(levelGroup).getByRole('radio', { name: '申万2级' })).not.toBeChecked();
    expect(container.querySelector('.sw-congestion-metric-select')).toBeInTheDocument();
  });

  it('切换到申万2级后按二级行业渲染', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    fireEvent.click(screen.getByRole('radio', { name: '申万2级' }));

    await waitFor(() => {
      const title = container.querySelector('.sw-congestion-heat-card');
      expect(title.textContent).toContain('二级行业拥挤度热力图');
    });
    // 「影视院线」同时出现在统计卡与热力图行里，这里断言热力图那一行。
    const heatNames = Array.from(container.querySelectorAll('.sw-congestion-name-cell'))
      .map((node) => node.textContent.trim());
    expect(heatNames.some((name) => name.startsWith('影视院线'))).toBe(true);
    expect(typedCongestionClient.getSwCycle).toHaveBeenLastCalledWith({ level: '2', days: 30 });
  });

  it('按契约读取 series 下的点位数组并显示数字', async () => {
    // 真实 Helix 响应的形状：series.turnoverRateFQuantile 是 [[下标, 分位值]] 数组。
    // 若 Java 把序列拍平到顶层或把点位换成 {index,value}，前端会静默渲染空格子。
    typedCongestionClient.getSwCongestion.mockResolvedValueOnce({
      coverageStart: '2010-01-04',
      coverageEnd: '2026-11-13',
      dates: ['2026-11-12', '2026-11-13'],
      levels: {
        '1': [{
          code: 'L1:传媒', name: '传媒', level: '1', parent: '', constituentCount: 129,
          latestTurnoverRate: 0.0736, latestAmountRatio: 5.057,
          latestTurnoverRateFQuantile: 97.35, latestAmountCongestionQuantile: 89.09,
          series: {
            turnoverRateFQuantile: [[0, 91.42], [1, 97.35]],
            amountCongestionQuantile: [[0, 84.17], [1, 89.09]]
          }
        }]
      }
    });

    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(container.querySelectorAll('.sw-congestion-cell').length).toBe(2));

    const cells = Array.from(container.querySelectorAll('.sw-congestion-cell'));
    expect(cells.map((cell) => cell.textContent)).toEqual(['91', '97']);
    expect(cells[0].style.background).not.toBe('transparent');
  });

  it('横向滚动时行业名称列固定在左侧', () => {
    const style = document.createElement('style');
    style.textContent = fs.readFileSync(path.join(__dirname, 'SwCongestion.css'), 'utf8');
    document.head.appendChild(style);
    const cell = document.createElement('div');
    cell.className = 'sw-congestion-name-cell';
    document.body.appendChild(cell);

    expect(getComputedStyle(cell).position).toBe('sticky');
    expect(getComputedStyle(cell).left).toBe('0px');

    cell.remove();
    style.remove();
  });

  it('横向滚动时当日列固定在右侧', () => {
    const style = document.createElement('style');
    style.textContent = fs.readFileSync(path.join(__dirname, 'SwCongestion.css'), 'utf8');
    document.head.appendChild(style);
    const cell = document.createElement('div');
    cell.className = 'sw-congestion-latest-cell';
    document.body.appendChild(cell);

    expect(getComputedStyle(cell).position).toBe('sticky');
    expect(getComputedStyle(cell).right).toBe('0px');

    cell.remove();
    style.remove();
  });

  it('页面宽度铺满内容区，不设置固定最大宽度', () => {
    const style = document.createElement('style');
    style.textContent = fs.readFileSync(path.join(__dirname, 'SwCongestion.css'), 'utf8');
    document.head.appendChild(style);
    const page = document.createElement('div');
    page.className = 'sw-congestion-page';
    document.body.appendChild(page);

    const computed = getComputedStyle(page);
    expect(computed.width).toBe('100%');
    expect(computed.maxWidth).toBe('');
    expect(computed.marginLeft).not.toBe('auto');
    expect(computed.marginRight).not.toBe('auto');

    page.remove();
    style.remove();
  });

  it('按横向滚动边界显示左右浮动箭头', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(container.querySelector('.sw-congestion-heat-scroll')).toBeInTheDocument());
    const scroll = container.querySelector('.sw-congestion-heat-scroll');
    Object.defineProperties(scroll, {
      clientWidth: { configurable: true, value: 400 },
      scrollWidth: { configurable: true, value: 1000 }
    });

    scroll.scrollLeft = 0;
    fireEvent.scroll(scroll);
    await waitFor(() => expect(screen.getByRole('button', { name: '向右滚动' })).toBeInTheDocument());
    expect(screen.queryByRole('button', { name: '向左滚动' })).not.toBeInTheDocument();

    scroll.scrollLeft = 300;
    fireEvent.scroll(scroll);
    await waitFor(() => expect(screen.getByRole('button', { name: '向左滚动' })).toBeInTheDocument());
    expect(screen.getByRole('button', { name: '向右滚动' })).toBeInTheDocument();

    scroll.scrollLeft = 600;
    fireEvent.scroll(scroll);
    await waitFor(() => expect(screen.queryByRole('button', { name: '向右滚动' })).not.toBeInTheDocument());
    expect(screen.getByRole('button', { name: '向左滚动' })).toBeInTheDocument();
  });

  it('点击左右箭头按可视宽度滚动', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(container.querySelector('.sw-congestion-heat-scroll')).toBeInTheDocument());
    const scroll = container.querySelector('.sw-congestion-heat-scroll');
    const scrollBy = jest.fn();
    Object.defineProperties(scroll, {
      clientWidth: { configurable: true, value: 400 },
      scrollWidth: { configurable: true, value: 1200 },
      scrollBy: { configurable: true, value: scrollBy }
    });

    scroll.scrollLeft = 0;
    fireEvent.scroll(scroll);
    fireEvent.click(await screen.findByRole('button', { name: '向右滚动' }));
    expect(scrollBy).toHaveBeenCalledWith({ left: 320, behavior: 'smooth' });

    scroll.scrollLeft = 400;
    fireEvent.scroll(scroll);
    fireEvent.click(await screen.findByRole('button', { name: '向左滚动' }));
    expect(scrollBy).toHaveBeenLastCalledWith({ left: -320, behavior: 'smooth' });
  });

  it('悬停箭头时持续缓慢滚动，移出后立即停止', async () => {
    const frames = installAnimationFrameMock();
    const { container, unmount } = render(<SwCongestion />);

    try {
      await waitFor(() => expect(container.querySelector('.sw-congestion-heat-scroll')).toBeInTheDocument());
      const scroll = container.querySelector('.sw-congestion-heat-scroll');
      Object.defineProperties(scroll, {
        clientWidth: { configurable: true, value: 400 },
        scrollWidth: { configurable: true, value: 1000 }
      });

      scroll.scrollLeft = 0;
      fireEvent.scroll(scroll);
      const right = await screen.findByRole('button', { name: '向右滚动' });
      fireEvent.mouseEnter(right);

      expect(frames.pendingCount()).toBe(1);
      frames.runFrame(1000);
      frames.runFrame(1100);
      expect(scroll.scrollLeft).toBeCloseTo(6);
      frames.runFrame(1150);
      expect(scroll.scrollLeft).toBeCloseTo(12);

      fireEvent.mouseLeave(right);
      const stoppedAt = scroll.scrollLeft;
      expect(frames.cancel).toHaveBeenCalled();
      expect(frames.pendingCount()).toBe(0);
      frames.runFrame(1200);
      expect(scroll.scrollLeft).toBe(stoppedAt);

      scroll.scrollLeft = 300;
      fireEvent.scroll(scroll);
      const left = await screen.findByRole('button', { name: '向左滚动' });
      fireEvent.mouseEnter(left);
      frames.runFrame(2000);
      frames.runFrame(2100);
      expect(scroll.scrollLeft).toBeCloseTo(294);
      fireEvent.mouseLeave(left);
    } finally {
      unmount();
      frames.restore();
    }
  });

  it('悬停滚动到边界后自动停止', async () => {
    const frames = installAnimationFrameMock();
    const { container, unmount } = render(<SwCongestion />);

    try {
      await waitFor(() => expect(container.querySelector('.sw-congestion-heat-scroll')).toBeInTheDocument());
      const scroll = container.querySelector('.sw-congestion-heat-scroll');
      Object.defineProperties(scroll, {
        clientWidth: { configurable: true, value: 400 },
        scrollWidth: { configurable: true, value: 1000 }
      });

      scroll.scrollLeft = 590;
      fireEvent.scroll(scroll);
      fireEvent.mouseEnter(await screen.findByRole('button', { name: '向右滚动' }));

      frames.runFrame(1000);
      frames.runFrame(1050);
      frames.runFrame(1100);
      expect(scroll.scrollLeft).toBe(600);
      expect(screen.queryByRole('button', { name: '向右滚动' })).not.toBeInTheDocument();

      const requestsAtBoundary = frames.request.mock.calls.length;
      frames.runFrame(1150);
      expect(frames.request.mock.calls).toHaveLength(requestsAtBoundary);
      expect(frames.pendingCount()).toBe(0);
    } finally {
      unmount();
      frames.restore();
    }
  });

  it('浮动箭头位于可滚动数据区内，不遮挡两侧固定列', () => {
    const css = fs.readFileSync(path.join(__dirname, 'SwCongestion.css'), 'utf8');

    expect(css).toMatch(/\.sw-congestion-scroll-hint-left\s*\{[^}]*left:\s*calc\(var\(--sw-congestion-name-width\)\s*\+\s*12px\)/s);
    expect(css).toMatch(/\.sw-congestion-scroll-hint-right\s*\{[^}]*right:\s*calc\(var\(--sw-congestion-latest-width\)\s*\+\s*12px\)/s);
  });

  it('加载失败时展示错误并可重试', async () => {
    typedCongestionClient.getSwCongestion.mockRejectedValueOnce(
      new Error('stockdata 不可用')
    );
    render(<SwCongestion />);

    await waitFor(() => expect(screen.getByText('申万行业热度扫描加载失败')).toBeInTheDocument());
    expect(screen.getByRole('button', { name: '重试' })).toBeInTheDocument();
  });

  it('板块周期状态默认收起，只展示统计条', async () => {
    render(<SwCongestion />);

    await waitFor(() => expect(screen.getByText('板块周期状态')).toBeInTheDocument());
    // 默认收起：统计条（状态名 + 数量）可见，分组清单不可见。
    expect(screen.getAllByText('退潮').length).toBeGreaterThan(0);
    expect(screen.queryByText('-5.27%')).not.toBeInTheDocument();
    expect(screen.queryByText('+6.89%')).not.toBeInTheDocument();
    expect(screen.queryByText('12 个行业')).not.toBeInTheDocument();
  });

  it('点击「展开」显示分组清单，点击「收起」隐藏', async () => {
    const { container } = render(<SwCongestion />);

    await waitFor(() => expect(screen.getByText('板块周期状态')).toBeInTheDocument());
    fireEvent.click(screen.getByRole('button', { name: /展开/ }));

    // 20 日涨跌幅带符号，负值显示为 -5.27%。
    await waitFor(() => expect(screen.getByText('-5.27%')).toBeInTheDocument());
    expect(screen.getByText('+6.89%')).toBeInTheDocument();
    // 「2」与「个行业」是分离的文本节点，匹配包含两者的分组头。
    const groupHeads = container.querySelectorAll('.sw-congestion-cycle-group-head');
    expect(groupHeads.length).toBe(2);
    expect(groupHeads[1].textContent).toBe('主升1 个行业');

    fireEvent.click(screen.getByRole('button', { name: /收起/ }));
    await waitFor(() => expect(screen.queryByText('-5.27%')).not.toBeInTheDocument());
  });

  it('周期状态接口失败时不影响拥挤度热力图', async () => {
    typedCongestionClient.getSwCycle.mockRejectedValueOnce(new Error('周期状态不可用'));
    const { container } = render(<SwCongestion />);

    await waitFor(() => expect(container.querySelectorAll('.sw-congestion-cell').length).toBeGreaterThan(0));
    expect(screen.queryByText('板块周期状态')).not.toBeInTheDocument();
  });

  it('指标下拉里提供「板块周期状态」分类', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    const option = await screen.findByTitle('板块周期状态');
    expect(option).toBeInTheDocument();
  });

  it('切到「板块周期状态」后按状态热力图渲染，格内是状态简称', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('板块周期状态'));

    await waitFor(() => {
      expect(container.querySelector('.sw-congestion-heat-card').textContent)
        .toContain('板块周期状态热力图');
    });
    const phaseCells = container.querySelectorAll('.sw-congestion-cell-phase');
    expect(phaseCells.length).toBeGreaterThan(0);
    // 格内是状态简称，不是分位数字。
    const marks = Array.from(phaseCells).map((cell) => cell.textContent);
    expect(marks.every((mark) => ['升', '启', '预', '降', '退', '冰'].includes(mark))).toBe(true);
    // 退潮(退) 与 主升(升) 都应出现在一级行业两行里。
    expect(marks).toContain('退');
    expect(marks).toContain('升');
  });

  it('四个视图都展示板块周期状态概览卡', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('板块周期状态')).toBeInTheDocument());

    // 分位视图：概览卡在首屏，作为四个视图共用的周期分布概览。
    expect(container.querySelector('.sw-congestion-cycle-card')).not.toBeNull();

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('板块周期状态'));

    await waitFor(() => {
      expect(container.querySelector('.sw-congestion-heat-card').textContent)
        .toContain('板块周期状态热力图');
    });
    // 周期状态视图同样保留概览卡：四个视图结构一致，不因视图切换少一块。
    expect(container.querySelector('.sw-congestion-cycle-card')).not.toBeNull();
  });

  it('周期状态热力图按风险排序：退潮在主升之前', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('板块周期状态'));

    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-cell-phase').length).toBeGreaterThan(0);
    });
    const names = Array.from(container.querySelectorAll('.sw-congestion-name-cell'))
      .map((node) => node.textContent.trim());
    // 表头是「行业」，之后第一行应是退潮的传媒，第二行才是主升的家用电器。
    expect(names[1]).toContain('传媒');
    expect(names[2]).toContain('家用电器');
  });

  it('分位视图筛选条可按档位过滤热力图', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());
    await waitFor(() => expect(container.querySelector('.sw-congestion-cell')).not.toBeNull());

    const totalRows = container.querySelectorAll('.sw-congestion-name-button').length;
    const filterBar = container.querySelector('[aria-label="分位档位筛选"]');
    expect(filterBar).not.toBeNull();

    // 筛选条与热力图色板同源：六档，边界 0–20 / 20–40 / 40–60 / 60–80 / 80–90 / 90+。
    const segments = Array.from(filterBar.querySelectorAll('.sw-congestion-filter-seg'));
    expect(segments.map((node) => node.querySelector('.sw-congestion-filter-label').textContent))
      .toEqual(['极低 <20', '偏低 20–40', '中性 40–60', '偏热 60–80', '拥挤 80–90', '极热 ≥90']);

    // 极热 ≥90：应只剩 1 行（传媒 97.35 分位）。
    fireEvent.click(screen.getByRole('button', { name: '极热 ≥90 1 个行业' }));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(1);
    });
    expect(container.querySelector('.sw-divergence-filter-chip').textContent)
      .toContain('显示 1 / 2 个行业');

    // 多选：再点一档，行数取并集（传媒 ≥90、银行 20–40）。
    fireEvent.click(screen.getByRole('button', { name: /偏低 20–40/ }));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(2);
    });
    expect(container.querySelector('.sw-divergence-filter-chip').textContent)
      .toContain('分位 偏低 20–40、极热 ≥90（并集）');

    // 取消极高档 → 只剩偏低档 1 行。
    fireEvent.click(screen.getByRole('button', { name: /偏低 20–40/ }));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(1);
    });

    // 全部取消 → 恢复全部行。
    fireEvent.click(screen.getByRole('button', { name: /偏低 20–40/ }));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(totalRows);
    });
  });

  it('分位视图筛选条恰好六档，且段色与热力图图例逐档一致', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());
    await waitFor(() => expect(container.querySelector('.sw-congestion-cell')).not.toBeNull());

    const filterBar = container.querySelector('[aria-label="分位档位筛选"]');
    expect(filterBar).not.toBeNull();
    const segments = Array.from(filterBar.querySelectorAll('.sw-congestion-filter-seg'));

    // 档位不能少：热力图图例是六色，筛选条就必须也是六档，
    // 否则用户按图例理解色阶时会对不上号。
    expect(segments).toHaveLength(6);
    expect(segments.map((node) => node.querySelector('.sw-congestion-filter-label').textContent))
      .toEqual(['极低 <20', '偏低 20–40', '中性 40–60', '偏热 60–80', '拥挤 80–90', '极热 ≥90']);

    // 段底色与图例色块同源：同一张色板，同一顺序。
    const legend = container.querySelector('.sw-congestion-legend');
    expect(legend).not.toBeNull();
    const legendColors = Array.from(legend.querySelectorAll('.sw-congestion-swatch'))
      .map((node) => node.style.background || node.style.backgroundColor);
    expect(legendColors).toHaveLength(6);

    const segmentColors = segments.map((node) => node.style.backgroundColor);
    expect(segmentColors).toEqual(legendColors);
  });

  it('周期状态筛选条可按相位过滤热力图', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('板块周期状态'));
    await waitFor(() => {
      expect(container.querySelector('.sw-congestion-cell-phase')).not.toBeNull();
    });
    expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(2);

    // 相位筛选条与概览卡上的状态胶囊操作的是同一份相位集合，
    // 所以同一个相位名有两个按钮——这里锁定筛选条里的那一个。
    const phaseBar = container.querySelector('[aria-label="周期状态筛选"]');
    const phaseButton = (name) => within(phaseBar).getByRole('button', { name });

    fireEvent.click(phaseButton('主升 1 个行业'));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(1);
    });
    expect(container.querySelector('.sw-divergence-filter-chip').textContent)
      .toContain('显示 1 / 2 个行业');

    // 多选取并集：退潮 + 主升 → 2 行。
    fireEvent.click(phaseButton(/退潮/));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(2);
    });

    // 全部取消 → 恢复全部行。
    fireEvent.click(phaseButton(/退潮/));
    fireEvent.click(phaseButton('主升 1 个行业'));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(2);
    });
  });

  it('周期状态图例覆盖六种状态', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('板块周期状态'));

    await waitFor(() => {
      expect(container.querySelector('.sw-congestion-phase-legend')).toBeInTheDocument();
    });
    const legend = container.querySelector('.sw-congestion-phase-legend').textContent;
    ['退潮', '主升', '降温', '启动', '预热', '冰点'].forEach((phase) => {
      expect(legend).toContain(phase);
    });
  });

  it('背离扫描视图渲染信号分布、矩阵与今日重点', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('趋势 × 拥挤背离'));

    await waitFor(() => {
      expect(container.querySelector('.sw-congestion-filter-bar')).toBeInTheDocument();
      expect(container.querySelector('.sw-divergence-matrix')).toBeInTheDocument();
      expect(container.querySelector('.sw-divergence-focus-card')).toBeInTheDocument();
    });

    // 背离视图与其它三个视图共用同一条筛选条组件。
    const signalBar = container.querySelector('.sw-congestion-filter-bar');
    expect(signalBar.getAttribute('aria-label')).toBe('今日信号分布');
    // 段内是「名称 数量 占比」三段式，数量与名称之间不靠空格分隔，
    // 这里按 DOM 节点断言，而不是按拼接后的整段文本。
    const segments = Array.from(signalBar.querySelectorAll('.sw-congestion-filter-seg'));
    const risk = segments.find((node) => node.textContent.startsWith('风险'));
    const caution = segments.find((node) => node.textContent.startsWith('警惕'));
    expect(risk.querySelector('.sw-congestion-filter-count').textContent).toBe('1');
    expect(caution.querySelector('.sw-congestion-filter-count').textContent).toBe('1');
    expect(risk.querySelector('.sw-congestion-filter-share').textContent).toBe('50%');
    expect(signalBar.textContent).not.toContain('未知');
    expect(container.querySelector('.sw-divergence-matrix').textContent).toContain('风险');
    expect(container.querySelector('.sw-divergence-focus-card').textContent).toContain('家用电器');
  });

  it('背离扫描的行业名点击后打开成分股抽屉并带上信号提示', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('趋势 × 拥挤背离'));

    fireEvent.click(await screen.findByRole('button', { name: '查看家用电器成分股' }));

    await waitFor(() => {
      expect(typedCongestionClient.getSwConstituents)
        // 点行业名进来的是热力图轴上的最后一天（周期接口的日期轴）。
        .toHaveBeenCalledWith({ level: '1', industry: '家用电器', end: '2026-11-18' });
      expect(document.querySelector('.sw-constituents-body')).not.toBeNull();
    });
    const drawer = document.querySelector('.sw-constituents-drawer');
    expect(within(drawer).getByText('家用电器')).toBeInTheDocument();
    expect(within(drawer).getByText('主升')).toBeInTheDocument();
    expect(within(drawer).getByText('趋势仍在，但交易已拥挤。追高性价比下降，注意量价背离。')).toBeInTheDocument();
  });

  it('背离扫描的今日重点行点击后打开成分股抽屉', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('趋势 × 拥挤背离'));

    fireEvent.click(await screen.findByRole('button', { name: '今日重点：查看家用电器成分股' }));

    await waitFor(() => {
      expect(typedCongestionClient.getSwConstituents).toHaveBeenCalled();
      expect(document.querySelector('.sw-constituents-body')).not.toBeNull();
    });
    const drawer = document.querySelector('.sw-constituents-drawer');
    expect(drawer).not.toBeNull();
    expect(within(drawer).getByText('家用电器')).toBeInTheDocument();
  });

  it('点击行业名打开成分股抽屉，并展示 5 日 / 20 日涨跌幅', async () => {
    render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    fireEvent.click(await screen.findByRole('button', { name: '查看传媒成分股' }));

    await waitFor(() => {
      expect(typedCongestionClient.getSwConstituents)
        // 点行业名进来的是最后一天：分位视图的日期轴末位是 2026-11-13。
        .toHaveBeenCalledWith({ level: '1', industry: '传媒', end: '2026-11-13' });
    });
    await waitFor(() => expect(document.querySelector('.sw-constituents-body')).not.toBeNull());

    const drawer = document.querySelector('.sw-constituents-drawer');
    expect(within(drawer).getByText('传媒')).toBeInTheDocument();
    expect(within(drawer).getByRole('button', { name: '按5日排序' })).toBeInTheDocument();
    expect(within(drawer).getByRole('button', { name: '按20日排序' })).toBeInTheDocument();
    expect(within(drawer).getByText('+12.40%')).toBeInTheDocument();
    expect(within(drawer).getByText('+30.10%')).toBeInTheDocument();
  });

  it('点击热力图某一天的格子，打开的是那一天的成分股', async () => {
    render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());
    await waitFor(() => {
      expect(document.querySelectorAll('.sw-congestion-cell').length).toBeGreaterThan(0);
    });

    // 传媒第一格对应日期轴的第一天（2026-11-12），不是最后一天。
    const firstCell = document.querySelectorAll('.sw-congestion-cell')[0];
    fireEvent.click(firstCell);

    await waitFor(() => {
      expect(typedCongestionClient.getSwConstituents)
        .toHaveBeenCalledWith({ level: '1', industry: '传媒', end: '2026-11-12' });
    });
  });

  it('点击热力图最后一格与点行业名一致，都落在最后一天', async () => {
    render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());
    await waitFor(() => {
      expect(document.querySelectorAll('.sw-congestion-cell').length).toBeGreaterThan(0);
    });

    const cells = document.querySelectorAll('.sw-congestion-cell');
    // 传媒行有两格（2026-11-12 / 2026-11-13），点第二格即最后一天。
    fireEvent.click(cells[1]);

    await waitFor(() => {
      expect(typedCongestionClient.getSwConstituents)
        .toHaveBeenCalledWith({ level: '1', industry: '传媒', end: '2026-11-13' });
    });
  });

  it('周期状态视图里点某一天的格子，同样进那一天的抽屉', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('板块周期状态'));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-cell-phase').length).toBeGreaterThan(0);
    });

    const firstCell = container.querySelectorAll('.sw-congestion-cell-phase')[0];
    fireEvent.click(firstCell);

    await waitFor(() => {
      expect(typedCongestionClient.getSwConstituents)
        // 周期状态按风险排序，传媒（退潮）排在最前一行；日期轴第一天是 2026-11-17。
        .toHaveBeenCalledWith({ level: '1', industry: '传媒', end: '2026-11-17' });
    });
  });

  it('无当日行情的成分股不会重复出现在平盘分组', async () => {
    render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    fireEvent.click(await screen.findByRole('button', { name: '查看传媒成分股' }));
    await waitFor(() => expect(document.querySelector('.sw-constituents-body')).not.toBeNull());

    const drawer = document.querySelector('.sw-constituents-drawer');
    expect(within(drawer).getAllByText('深康佳A')).toHaveLength(1);
    expect(within(drawer).getByText('无当日行情')).toBeInTheDocument();
  });

  it('周期状态热力图的行业名同样可以打开成分股抽屉', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('板块周期状态'));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-cell-phase').length).toBeGreaterThan(0);
    });

    fireEvent.click(screen.getByRole('button', { name: '查看家用电器成分股' }));

    await waitFor(() => {
      expect(typedCongestionClient.getSwConstituents)
        .toHaveBeenCalledWith({ level: '1', industry: '家用电器', end: '2026-11-18' });
    });
  });

  it('关闭成分股抽屉后回到热力图，不刷新主数据', async () => {
    render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());
    fireEvent.click(await screen.findByRole('button', { name: '查看传媒成分股' }));
    await waitFor(() => expect(document.querySelector('.sw-constituents-body')).not.toBeNull());

    fireEvent.click(document.querySelector('.ant-drawer-close'));

    await waitFor(() => expect(document.querySelector('.sw-constituents-body')).toBeNull());
    expect(typedCongestionClient.getSwCongestion).toHaveBeenCalledTimes(1);
  });

  it('四个视图的筛选条是同一套结构：名称 + 数量 + 占比', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());
    await waitFor(() => expect(container.querySelector('.sw-congestion-filter-bar')).not.toBeNull());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    const expectedLabels = {
      等权换手率分位: '分位档位筛选',
      成交额占比分位: '分位档位筛选',
      板块周期状态: '周期状态筛选',
      '趋势 × 拥挤背离': '今日信号分布'
    };

    for (const [view, ariaLabel] of Object.entries(expectedLabels)) {
      fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
      // 下拉选项与已选中的值 title 相同，用 getAllByTitle 取第一个（选项）。
      fireEvent.click((await screen.findAllByTitle(view))[0]);
      await waitFor(() => {
        const bar = container.querySelector('.sw-congestion-filter-bar');
        expect(bar).not.toBeNull();
        expect(bar.getAttribute('aria-label')).toBe(ariaLabel);
      });

      const segments = Array.from(container.querySelectorAll('.sw-congestion-filter-seg'));
      expect(segments.length).toBeGreaterThan(0);
      segments.forEach((segment) => {
        // 三段式在四个视图里都在：名称、数量、占比。
        expect(segment.querySelector('.sw-congestion-filter-label')).not.toBeNull();
        expect(segment.querySelector('.sw-congestion-filter-count').textContent).toMatch(/^\d+$/);
        expect(segment.querySelector('.sw-congestion-filter-share').textContent).toMatch(/%$/);
      });
    }
  });

  it('相位筛选在四个视图里都生效（跨视图共用一份相位数据）', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    const views = ['等权换手率分位', '成交额占比分位', '板块周期状态', '趋势 × 拥挤背离'];

    // 第一个视图里点概览卡上的「退潮」胶囊。
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click((await screen.findAllByTitle(views[0]))[0]);
    await waitFor(() => expect(container.querySelectorAll('.sw-congestion-name-button').length).toBeGreaterThan(0));
    fireEvent.click(container.querySelector('.sw-congestion-cycle-chip[aria-label^="退潮"]'));
    await waitFor(() => {
      expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(1);
    });

    // 相位筛选是跨视图的一份状态：切到另外三个视图，不用重选就该继续生效。
    for (const view of views.slice(1)) {
      fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
      fireEvent.click((await screen.findAllByTitle(view))[0]);
      await waitFor(() => {
        expect(container.querySelectorAll('.sw-congestion-name-button').length).toBe(1);
      });
      expect(container.querySelector('.sw-divergence-filter-chip').textContent)
        .toContain('相位 退潮（并集）');
      expect(container.querySelector('.sw-congestion-cycle-chip.is-active')).not.toBeNull();
    }
  });

  it('指标下拉提供「板块机会筛选」，切换后渲染筛选工作台而不是热力图', async () => {
    const { container } = render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    const metricSelect = container.querySelector('.sw-congestion-metric-select');
    fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
    fireEvent.click(await screen.findByTitle('板块机会筛选'));

    await waitFor(() => expect(screen.getByText('筛选条件')).toBeInTheDocument());
    await waitFor(() => expect(screen.getByText('中际旭创')).toBeInTheDocument());
    expect(container.querySelector('.sw-congestion-heat-card')).toBeNull();
    expect(container.querySelector('.sw-candidates-layout')).not.toBeNull();
    // 机会筛选有自己的数据源，不能复用卡方热力图的分位格。
    expect(typedCongestionClient.getSwCandidates).toHaveBeenCalled();
  });

  it('成分股接口失败时只影响抽屉，热力图仍可用', async () => {
    typedCongestionClient.getSwConstituents.mockRejectedValueOnce({
      response: { data: { message: '成分股服务暂不可用' } }
    });
    render(<SwCongestion />);
    await waitFor(() => expect(screen.getByText('申万行业热度扫描')).toBeInTheDocument());

    fireEvent.click(await screen.findByRole('button', { name: '查看传媒成分股' }));

    await waitFor(() => expect(screen.getByText('成分股加载失败')).toBeInTheDocument());
    expect(screen.getByText('成分股服务暂不可用')).toBeInTheDocument();
    expect(screen.getByText('一级行业拥挤度热力图')).toBeInTheDocument();
  });
});
