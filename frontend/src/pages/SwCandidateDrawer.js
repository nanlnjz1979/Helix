import React, { useEffect, useState } from 'react';
import { Button, Drawer, Empty, Spin, Typography } from 'antd';
import { ArrowRightOutlined } from '@ant-design/icons';
import { typedCongestionClient } from '../services/typedHelixApi';
import StockDailyChart from './StockDailyChart';

const { Text } = Typography;

const DAILY_DAYS = 60;

// 每条规则给出「通过」与「未通过」两套说明：只写通过理由的话，未通过的
// 规则会变成一句看不懂的否定，读者容易误以为候选被筛掉了。
const RULE_TEXT = {
  notCrowded: {
    label: '不拥挤',
    passed: '自身换手分位低，接力空间尚未被挤满。',
    failed: '自身换手分位高于阈值，接力空间可能已经被挤满。'
  },
  moderateGain: {
    label: '涨幅温和',
    passed: '最大单日贡献不高，不是靠一天跳涨拉起来的。',
    failed: '最大单日贡献超过阈值，或 20 日涨幅不为正（此时该指标无定义）。'
  },
  fundamental: {
    label: '基本面为正',
    passed: '最新已披露报告期的 ROE 与经营现金流都为正。',
    failed: '最新已披露报告期未同时满足 ROE 与经营现金流为正。'
  },
  relStrong: {
    label: '板块内强势',
    passed: '相对板块强度达标。研究里这是负向因子，只作过热对照。',
    failed: '相对板块强度未达标。研究里这是负向因子，不达标不构成减分。'
  }
};

function formatPercent(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  const number = Number(value);
  return `${number > 0 ? '+' : ''}${number.toFixed(2)}%`;
}

function formatAmount(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  const number = Number(value);
  if (Math.abs(number) >= 1e8) return `${(number / 1e8).toFixed(2)} 亿`;
  if (Math.abs(number) >= 1e4) return `${(number / 1e4).toFixed(0)} 万`;
  return `${Number(value).toFixed(0)} 元`;
}

function formatRoe(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  return Number(value).toFixed(2);
}

function returnClass(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '';
  return Number(value) > 0 ? 'is-up' : Number(value) < 0 ? 'is-down' : '';
}

export default function SwCandidateDrawer({
  open, candidate, asOf, dark, onClose, onOpenIndustry
}) {
  const [daily, setDaily] = useState({ loading: false, error: null, data: null });

  useEffect(() => {
    if (!open || !candidate?.code) {
      setDaily({ loading: false, error: null, data: null });
      return undefined;
    }
    let cancelled = false;
    setDaily({ loading: true, error: null, data: null });
    typedCongestionClient.getSwConstituentDaily({
      code: candidate.code,
      days: DAILY_DAYS,
      ...(asOf ? { end: asOf } : {})
    })
      .then((data) => {
        if (!cancelled) setDaily({ loading: false, error: null, data });
      })
      .catch((error) => {
        if (!cancelled) {
          setDaily({
            loading: false,
            data: null,
            error: error?.response?.data?.message || error?.message || '日线加载失败'
          });
        }
      });
    return () => { cancelled = true; };
  }, [open, candidate?.code, asOf]);

  const quantile = candidate?.selfTurnoverQuantile;
  const rules = candidate?.rules || {};
  const ruleKeys = Object.keys(RULE_TEXT);

  return (
    <Drawer
      open={open}
      width={440}
      onClose={onClose}
      className="sw-candidate-drawer"
      title={candidate ? (
        <div className="sw-candidate-drawer-title">
          <span>{candidate.name || candidate.code}</span>
          <Text type="secondary">{candidate.code}</Text>
        </div>
      ) : '候选依据'}
    >
      {!candidate && <Empty description="没有选中的候选" />}
      {candidate && (
        <div className="sw-candidate-drawer-body">
          <div className="sw-candidate-drawer-sub">
            <span className="sw-candidates-phase-dot" data-phase={candidate.industryPhase} />
            {candidate.industry}
            <em>{candidate.industryPhase}</em>
            <span className="sw-candidate-drawer-group">{candidate.group === 'overheated' ? '已过热（警示）' : '候选'}</span>
          </div>

          {candidate.overheated && (
            <div className="sw-candidate-drawer-warning">
              自身换手分位已到 {quantile === null ? '--' : Number(quantile).toFixed(0)}。
              研究里这一层的门槛是 70 分位：过了它（「不拥挤」）20 日胜率 48.5%，
              没过的只有 45.6%~46.7%；若同时是板块内强势，会掉到 37.0%、均值 −1.64%。
              研究没有单独测 90 分位，这是按同一分位推的保守提示，不是买卖建议。
            </div>
          )}

          <div className="sw-candidate-kpis">
            <div>
              <em>20 日涨幅</em>
              <b className={returnClass(candidate.return20)}>{formatPercent(candidate.return20)}</b>
            </div>
            <div>
              <em>相对板块</em>
              <b className={returnClass(candidate.relStrength)}>{formatPercent(candidate.relStrength)}</b>
            </div>
            <div>
              <em>自身换手分位</em>
              <b>{quantile === null ? '--' : Number(quantile).toFixed(0)}</b>
            </div>
            <div>
              <em>最大单日贡献</em>
              <b>{candidate.singleDayShare === null ? '--' : `${(Number(candidate.singleDayShare) * 100).toFixed(0)}%`}</b>
            </div>
            <div>
              <em>日均成交额</em>
              <b>{formatAmount(candidate.amount20)}</b>
            </div>
            <div>
              <em>ROE / 现金流</em>
              <b>{formatRoe(candidate.roe)} / {formatAmount(candidate.operatingCashFlow)}</b>
            </div>
          </div>

          <div className="sw-candidate-quantile-bar">
            <div className="sw-candidate-quantile-head">
              <span>自身换手分位</span>
              <span>0 低 · 100 高</span>
            </div>
            <div className="sw-candidate-quantile-track">
              <i style={{ width: `${Math.max(2, Math.min(100, Number(quantile) || 0))}%` }} />
              <span className="sw-candidate-quantile-mark" style={{ left: '70%' }} title="默认阈值 70" />
              <span className="sw-candidate-quantile-mark is-hot" style={{ left: '90%' }} title="过热阈值 90" />
            </div>
          </div>

          <div className="sw-candidate-section-title">价格与量能（前复权）</div>
          <StockDailyChart
            loading={daily.loading}
            error={daily.error}
            series={daily.data?.series}
            days={DAILY_DAYS}
            name={`${candidate.code} ${candidate.name || ''}`}
          />

          <div className="sw-candidate-section-title">为什么在候选里</div>
          <div className="sw-candidate-rule-list">
            {ruleKeys.map((key) => {
              const passed = Boolean(rules[key]);
              const warning = key === 'relStrong' && passed;
              return (
                <div
                  key={key}
                  className={`sw-candidate-rule-row${passed ? ' is-pass' : ' is-fail'}${warning ? ' is-warning' : ''}`}
                >
                  <span className="sw-candidate-rule-icon">{passed ? '✓' : '✕'}</span>
                  <span className="sw-candidate-rule-label">{RULE_TEXT[key].label}</span>
                  <span className="sw-candidate-rule-hint">
                    {warning
                      ? '这是研究里的负向因子；通过反而说明短线动量和拥挤度偏高。'
                      : RULE_TEXT[key][passed ? 'passed' : 'failed']}
                  </span>
                </div>
              );
            })}
          </div>

          <div className="sw-candidate-drawer-footnote">
            口径：板块拥挤度按 as-of 扩张窗口重算；个股换手分位参考窗自 2020-11-01 起，
            当前值不参与自己的秩；财务按披露日 as-of。行业成分取当前快照，存在幸存者偏差。
          </div>

          <Button
            block
            icon={<ArrowRightOutlined />}
            onClick={() => onOpenIndustry?.(candidate.industry, asOf)}
          >
            查看所属板块成分股
          </Button>
        </div>
      )}
    </Drawer>
  );
}
