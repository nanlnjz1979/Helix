import React from 'react';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import '@testing-library/jest-dom';
import SwCandidatesPanel from './SwCandidatesPanel';
import { typedCongestionClient } from '../services/typedHelixApi';

jest.setTimeout(20000);

jest.mock('../services/typedHelixApi', () => ({
  typedCongestionClient: {
    getSwCandidates: jest.fn(),
    getSwConstituentDaily: jest.fn()
  }
}));

// echarts 在 jsdom 里没有 canvas；候选抽屉只关心结构，不关心画布。
jest.mock('echarts-for-react', () => ({
  __esModule: true,
  default: () => <div data-testid="echarts" />
}));

const CANDIDATES = {
  asOf: '2026-11-20',
  industries: [
    { name: '半导体', indexCode: '801702', phase: '预热', congestion: 30.2, momentum20: 4.1 },
    { name: '钢铁', indexCode: '801040', phase: '启动', congestion: 46.0, momentum20: 2.2 },
    { name: '煤炭', indexCode: '801950', phase: '主升', congestion: 81.0, momentum20: 8.0 }
  ],
  stocks: [
    {
      code: '300308', name: '中际旭创', industry: '半导体', industryCode: '801702',
      industryPhase: '预热', industryCongestion: 30.2, return20: 6.2,
      relStrength: -1.8, selfTurnoverQuantile: 38.0, singleDayShare: 0.2,
      amount20: 1800000000, roe: 0.12, operatingCashFlow: 100000000,
      rules: { notCrowded: true, moderateGain: true, fundamental: true, relStrong: false },
      overheated: false, group: 'notCrowded'
    },
    {
      code: '300309', name: '吉艾科技', industry: '半导体', industryCode: '801702',
      industryPhase: '预热', industryCongestion: 30.2, return20: 22.0,
      relStrength: 18.0, selfTurnoverQuantile: 95.0, singleDayShare: 0.7,
      amount20: 800000000, roe: -0.03, operatingCashFlow: -200000000,
      rules: { notCrowded: false, moderateGain: false, fundamental: false, relStrong: true },
      overheated: true, group: 'overheated'
    },
    {
      code: '600001', name: '邯郸钢铁', industry: '钢铁', industryCode: '801040',
      industryPhase: '启动', industryCongestion: 46.0, return20: 1.2,
      relStrength: -2.0, selfTurnoverQuantile: 80.0, singleDayShare: 0.3,
      amount20: 600000000, roe: 0.08, operatingCashFlow: 30000000,
      rules: { notCrowded: false, moderateGain: true, fundamental: true, relStrong: false },
      overheated: false, group: 'moderate'
    }
  ],
  summary: {
    industryCount: 3, studyIndustryCount: 2,
    candidateCount: 142, overheatedCount: 23, returnedCount: 3
  },
  thresholds: {
    selfQuantileMax: 70, relStrengthMin: 15, singleDayShareMax: 0.4,
    enableNotCrowded: true, enableModerateGain: true,
    enableFundamental: false, enableRelStrong: false
  }
};

const DAILY = {
  code: '300308',
  series: [
    { date: '2026-11-19', open: 26.1, high: 27.2, low: 25.3, close: 26.9, volume: 12000000, amount: 130000000, turnover: 0.05 },
    { date: '2026-11-20', open: 26.08, high: 27.19, low: 25.34, close: 26.4, volume: 11000000, amount: 120000000, turnover: 0.046 }
  ]
};

beforeEach(() => {
  typedCongestionClient.getSwCandidates.mockReset();
  typedCongestionClient.getSwCandidates.mockResolvedValue(CANDIDATES);
  typedCongestionClient.getSwConstituentDaily.mockReset();
  typedCongestionClient.getSwConstituentDaily.mockResolvedValue(DAILY);
});

describe('板块机会筛选面板', () => {
  it('按分组渲染候选，并显示服务端与列表计数', async () => {
    const { container } = render(<SwCandidatesPanel level="2" dark={false} />);

    await waitFor(() => expect(screen.getByText('中际旭创')).toBeInTheDocument());

    const groupTitles = Array.from(container.querySelectorAll('.sw-candidates-group-title'))
      .map((node) => node.textContent);
    expect(groupTitles).toEqual(['不拥挤', '涨幅温和', '已过热']);

    // 统计卡：列表内正向候选 2 只（中际旭创 + 邯郸钢铁），服务端 142。
    const stats = container.querySelectorAll('.sw-candidates-summary .ant-statistic');
    expect(stats[0].textContent).toContain('2');
    expect(stats[0].textContent).toContain('142');
    expect(stats[2].textContent).toContain('1');
    expect(stats[2].textContent).toContain('23');
  });

  it('默认请求不带硬筛，阈值与研究口径一起透传', async () => {
    render(<SwCandidatesPanel level="2" dark={false} />);

    await waitFor(() => expect(typedCongestionClient.getSwCandidates).toHaveBeenCalled());
    expect(typedCongestionClient.getSwCandidates).toHaveBeenCalledWith({
      level: '2',
      selfQuantileMax: 70,
      relStrengthMin: 15,
      singleDayShareMax: 0.4,
      enableNotCrowded: true,
      enableModerateGain: true,
      enableFundamental: false,
      enableRelStrong: false
    });
  });

  it('打开基本面开关后重新请求，并把硬筛传给服务端', async () => {
    render(<SwCandidatesPanel level="2" dark={false} />);
    await waitFor(() => expect(screen.getByText('中际旭创')).toBeInTheDocument());

    fireEvent.click(screen.getByRole('switch', { name: '基本面为正' }));

    await waitFor(() => {
      expect(typedCongestionClient.getSwCandidates).toHaveBeenLastCalledWith(
        expect.objectContaining({ enableFundamental: true })
      );
    }, { timeout: 2000 });
  });

  it('取消「启动」板块后，只显示预热板块的候选', async () => {
    const { container } = render(<SwCandidatesPanel level="2" dark={false} />);
    await waitFor(() => expect(screen.getByText('邯郸钢铁')).toBeInTheDocument());

    const option = Array.from(container.querySelectorAll('.sw-candidates-phase-option'))
      .find((node) => node.textContent.startsWith('启动'));
    fireEvent.click(option.querySelector('input[type="checkbox"]'));

    await waitFor(() => expect(screen.queryByText('邯郸钢铁')).not.toBeInTheDocument());
    expect(screen.getByText('中际旭创')).toBeInTheDocument();
    // 板块筛选是纯展示层过滤，不重新请求服务端。
    expect(typedCongestionClient.getSwCandidates).toHaveBeenCalledTimes(1);
  });

  it('点击候选行打开抽屉，并展示规则依据与日线', async () => {
    render(<SwCandidatesPanel level="2" dark={false} />);
    await waitFor(() => expect(screen.getByText('中际旭创')).toBeInTheDocument());

    fireEvent.click(screen.getByRole('button', { name: '查看中际旭创的候选依据' }));

    await waitFor(() => expect(document.querySelector('.sw-candidate-drawer-body')).not.toBeNull());
    const drawer = document.querySelector('.sw-candidate-drawer');
    expect(within(drawer).getByText('为什么在候选里')).toBeInTheDocument();
    expect(within(drawer).getByText('不拥挤')).toBeInTheDocument();
    expect(within(drawer).getByText('板块内强势')).toBeInTheDocument();
    expect(within(drawer).getByText(/自身换手分位低/)).toBeInTheDocument();
    expect(typedCongestionClient.getSwConstituentDaily)
      .toHaveBeenCalledWith({ code: '300308', days: 60, end: '2026-11-20' });
  });

  it('过热个股在抽屉里明确给出风险提示', async () => {
    render(<SwCandidatesPanel level="2" dark={false} />);
    await waitFor(() => expect(screen.getByText('吉艾科技')).toBeInTheDocument());

    fireEvent.click(screen.getByRole('button', { name: '查看吉艾科技的候选依据' }));

    await waitFor(() => expect(document.querySelector('.sw-candidate-drawer-warning')).not.toBeNull());
    // 过热提示要区分「自身拥挤」与「强势 + 自身拥挤」两个研究结论：
    // 37.0% 是后者（rel 层通过）的数字，不能直接套到单纯自身拥挤的票上。
    const warning = document.querySelector('.sw-candidate-drawer-warning').textContent;
    expect(warning).toContain('过了它（「不拥挤」）20 日胜率 48.5%');
    expect(warning).toContain('若同时是板块内强势，会掉到 37.0%');
    expect(warning).not.toContain('20 日胜率只有 37%');
  });

  it('接口失败时显示错误并可重试', async () => {
    typedCongestionClient.getSwCandidates.mockRejectedValueOnce({
      response: { data: { message: '候选服务暂不可用' } }
    });
    render(<SwCandidatesPanel level="2" dark={false} />);

    await waitFor(() => expect(screen.getByText('板块机会筛选加载失败')).toBeInTheDocument());
    expect(screen.getByText('候选服务暂不可用')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '重试' })).toBeInTheDocument();
  });
});
