import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Drawer, Empty, Input, Spin, Tag } from 'antd';
import { ReloadOutlined, SearchOutlined } from '@ant-design/icons';
import { typedCongestionClient } from '../services/typedHelixApi';
import StockDailyChart from './StockDailyChart';

const { Search } = Input;

// 周期状态标签配色：与热力图一致，抽屉标题里只做弱提示，不抢成分股表。
const PHASE_TAG_STYLE = {
  退潮: { background: '#d9483f', color: '#fff' },
  主升: { background: '#ef8a6e', color: '#fff' },
  降温: { background: '#f6c489', color: '#1f2937' },
  启动: { background: '#c6dbf1', color: '#1f2937' },
  预热: { background: '#e9f0f8', color: '#1f2937' },
  冰点: { background: '#dfe7ee', color: '#4a5b6b' }
};

const DISTRIBUTION_COLORS = ['#12603c', '#2f8a5f', '#8fc7a8', '#efb3ad', '#c7362f'];

// 展开个股时回看的交易日数。30 日约一个半月，能看出近期形态又不至于太挤。
const DAILY_DAYS = 30;

const COLUMNS = [
  { key: 'code', label: '代码', align: 'left' },
  { key: 'name', label: '名称', align: 'left' },
  { key: 'close', label: '现价', align: 'right' },
  { key: 'pct1d', label: '涨跌幅', align: 'right' },
  { key: 'pct5d', label: '5日', align: 'right' },
  { key: 'pct20d', label: '20日', align: 'right' },
  { key: 'amount', label: '成交额', align: 'right' }
];

function formatPercent(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  const number = Number(value);
  return `${number > 0 ? '+' : ''}${number.toFixed(2)}%`;
}

function formatNumber(value, digits = 2) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  return Number(value).toFixed(digits);
}

function formatAmount(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  return `${Number(value).toFixed(2)} 亿`;
}

function returnClass(value) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '';
  return Number(value) > 0 ? 'is-up' : Number(value) < 0 ? 'is-down' : '';
}

function errorText(error) {
  return error?.response?.data?.message || error?.response?.data?.code || error?.message || '请求失败，请稍后重试';
}

function compareValues(a, b, key, direction) {
  const left = a[key];
  const right = b[key];
  // 不可计算值始终沉底，避免「--」在升序时跑到最前面。
  if ((left === null || left === undefined) && (right === null || right === undefined)) return 0;
  if (left === null || left === undefined) return 1;
  if (right === null || right === undefined) return -1;
  if (typeof left === 'string' || typeof right === 'string') {
    return String(left).localeCompare(String(right), 'zh-CN') * direction;
  }
  return (Number(left) - Number(right)) * direction;
}

export default function SwConstituentsDrawer({ open, selection, onClose }) {
  const [state, setState] = useState({ loading: false, error: null, data: null });
  const [reloadKey, setReloadKey] = useState(0);
  const [filter, setFilter] = useState('all');
  const [search, setSearch] = useState('');
  const [sort, setSort] = useState(null);
  // 展开的股票代码；null 表示没有展开任何一只。
  // 展开的是「行」，不是「股票」——表格会按涨跌幅重排，行位置会变，
  // 用代码定位比用行下标稳。
  const [expandedCode, setExpandedCode] = useState(null);
  const [daily, setDaily] = useState({ loading: false, error: null, data: null, code: null });

  const level = selection?.level;
  const industry = selection?.name;
  // 查看的截止日：热力图里点某一天的格子进来就是那一天，
  // 点行业名进来则是最后一天（end 留空，后端取当天）。
  const end = selection?.end || undefined;

  useEffect(() => {
    if (!open || !industry || !level) return undefined;
    let cancelled = false;
    setState({ loading: true, error: null, data: null });
    typedCongestionClient.getSwConstituents({ level, industry, end })
      .then((data) => {
        if (!cancelled) setState({ loading: false, error: null, data });
      })
      .catch((error) => {
        if (!cancelled) setState({ loading: false, error, data: null });
      });
    return () => { cancelled = true; };
  }, [open, level, industry, end, reloadKey]);

  // 切换到另一个行业时重置筛选和排序，避免上一只行业的搜索词让新表变空。
  useEffect(() => {
    setFilter('all');
    setSearch('');
    setSort(null);
    setExpandedCode(null);
    setDaily({ loading: false, error: null, data: null, code: null });
  }, [industry, level, end]);

  // 展开某只股票时按需取它的日线序列。
  // 再次点击同一只会先收起（expandedCode 置 null），不会重复请求。
  useEffect(() => {
    if (!expandedCode) {
      setDaily({ loading: false, error: null, data: null, code: null });
      return undefined;
    }
    let cancelled = false;
    setDaily({ loading: true, error: null, data: null, code: expandedCode });
    typedCongestionClient.getSwConstituentDaily({ code: expandedCode, days: DAILY_DAYS })
      .then((data) => {
        if (!cancelled) setDaily({ loading: false, error: null, data, code: expandedCode });
      })
      .catch((error) => {
        if (!cancelled) setDaily({ loading: false, error, data: null, code: expandedCode });
      });
    return () => { cancelled = true; };
  }, [expandedCode]);

  const toggleExpanded = useCallback((code) => {
    setExpandedCode((previous) => (previous === code ? null : code));
  }, []);

  const data = state.data;
  const stocks = data?.stocks || [];

  const filtered = useMemo(() => {
    const keyword = search.trim().toLowerCase();
    return stocks.filter((stock) => {
      if (filter === 'up' && !(Number(stock.pct1d) > 0)) return false;
      if (filter === 'down' && !(Number(stock.pct1d) < 0)) return false;
      if (!keyword) return true;
      return String(stock.code).toLowerCase().includes(keyword)
        || String(stock.name).toLowerCase().includes(keyword);
    });
  }, [stocks, filter, search]);

  const grouped = useMemo(() => {
    const hasPct1d = (stock) => stock.pct1d !== null && stock.pct1d !== undefined;
    const gains = filtered.filter((stock) => hasPct1d(stock) && Number(stock.pct1d) > 0)
      .sort((a, b) => Number(b.pct1d) - Number(a.pct1d));
    const losses = filtered.filter((stock) => hasPct1d(stock) && Number(stock.pct1d) < 0)
      .sort((a, b) => Number(a.pct1d) - Number(b.pct1d));
    const flats = filtered.filter((stock) => hasPct1d(stock) && Number(stock.pct1d) === 0)
      .sort((a, b) => a.code.localeCompare(b.code));
    const unavailable = filtered.filter((stock) => !hasPct1d(stock))
      .sort((a, b) => a.code.localeCompare(b.code));
    return { gains, losses, flats, unavailable };
  }, [filtered]);

  function toggleSort(key) {
    setSort((previous) => {
      if (previous?.key === key) {
        return { key, direction: previous.direction === 'asc' ? 'desc' : 'asc' };
      }
      return { key, direction: 'desc' };
    });
  }

  const flatRows = useMemo(() => {
    if (!sort) return filtered;
    return [...filtered].sort((a, b) => compareValues(a, b, sort.key, sort.direction === 'asc' ? 1 : -1));
  }, [filtered, sort]);

  const distributionTotal = data?.summary?.distribution?.reduce((sum, item) => sum + Number(item.count || 0), 0) || 0;
  const levelLabel = level === '2' ? '二级行业' : '一级行业';
  const phaseStyle = selection?.phase ? PHASE_TAG_STYLE[selection.phase] : null;
  // 背离信号副标题：来自热力图冻结的信号语义，不在抽屉里重算。
  const divergenceHint = selection?.divergenceHint || null;

  function renderStockRow(stock) {
    const expanded = expandedCode === stock.code;
    return (
      <React.Fragment key={stock.code}>
        <tr
          className={`sw-constituents-row${expanded ? ' is-expanded' : ''}`}
          onClick={() => toggleExpanded(stock.code)}
        >
          <td className="sw-constituents-code">{stock.code}</td>
          <td className="sw-constituents-name">{stock.name}</td>
          <td className="sw-constituents-num">{formatNumber(stock.close)}</td>
          <td className={`sw-constituents-num ${returnClass(stock.pct1d)}`}>{formatPercent(stock.pct1d)}</td>
          <td className={`sw-constituents-num ${returnClass(stock.pct5d)}`}>{formatPercent(stock.pct5d)}</td>
          <td className={`sw-constituents-num ${returnClass(stock.pct20d)}`}>{formatPercent(stock.pct20d)}</td>
          <td className="sw-constituents-num sw-constituents-amount">{formatAmount(stock.amount)}</td>
        </tr>
        {expanded && (
          <tr className="sw-constituents-detail-row">
            <td colSpan={COLUMNS.length}>
              <StockDailyChart
                loading={daily.loading}
                error={daily.error ? errorText(daily.error) : null}
                series={daily.data?.series}
                days={DAILY_DAYS}
                name={`${stock.code} ${stock.name}`}
              />
            </td>
          </tr>
        )}
      </React.Fragment>
    );
  }

  function renderGroupRow(key, label, rows, className = '') {
    if (!rows.length) return null;
    return (
      <tr key={key} className="sw-constituents-group-row">
        <td colSpan={COLUMNS.length}>
          <b className={className}>{label}</b>
          <span> · {rows.length} 只，按涨跌幅排序</span>
        </td>
      </tr>
    );
  }

  const groupedMode = !sort && filter === 'all';

  return (
    <Drawer
      open={open}
      placement="right"
      width={760}
      onClose={onClose}
      destroyOnClose
      className="sw-constituents-drawer"
      title={(
        <div className="sw-constituents-title">
          <span className="sw-constituents-title-name">{selection?.name || '行业成分股'}</span>
          <Tag className="sw-constituents-level-tag">{levelLabel}</Tag>
          {/* 点了历史某一天的格子进来时，把那一天标出来：
              抽屉里的「当日」指的是这一行点开的日期，不是今天。 */}
          {selection?.end && (
            <Tag className="sw-constituents-date-tag">{selection.end}</Tag>
          )}
          {selection?.phase && (
            <Tag style={phaseStyle} className="sw-constituents-phase-tag">{selection.phase}</Tag>
          )}
        </div>
      )}
    >
      {state.loading && (
        <div className="sw-constituents-loading">
          <Spin />
          <span>正在加载成分股行情...</span>
        </div>
      )}

      {!state.loading && state.error && (
        <Alert
          type="error"
          showIcon
          message="成分股加载失败"
          description={errorText(state.error)}
          action={(
            <Button
              size="small"
              icon={<ReloadOutlined />}
              onClick={() => setReloadKey((key) => key + 1)}
            >
              重试
            </Button>
          )}
        />
      )}

      {!state.loading && !state.error && data && (
        <div className="sw-constituents-body">
          {divergenceHint && (
            <Alert
              type="info"
              showIcon
              className="sw-constituents-divergence-hint"
              message={selection.divergenceLabel}
              description={divergenceHint}
            />
          )}
          <div className="sw-constituents-meta">
            数据日期 {data.date} · {data.constituentCount} 只成分股 · {data.quotedCount} 只有当日行情
            {level === '2' && data.parent ? ` · 所属 ${data.parent}` : ''}
          </div>

          <div className="sw-constituents-stats">
            <div className="sw-constituents-stat">
              <div className="sw-constituents-stat-label">涨跌中位数</div>
              <div className={`sw-constituents-stat-value ${returnClass(data.summary.medianPct1d)}`}>
                {formatPercent(data.summary.medianPct1d)}
              </div>
            </div>
            <div className="sw-constituents-stat">
              <div className="sw-constituents-stat-label">上涨 / 下跌</div>
              <div className="sw-constituents-stat-value">
                <span className="is-up">{data.summary.up}</span>
                <small> / </small>
                <span className="is-down">{data.summary.down}</span>
              </div>
            </div>
            <div className="sw-constituents-stat">
              <div className="sw-constituents-stat-label">平均涨跌幅</div>
              <div className={`sw-constituents-stat-value ${returnClass(data.summary.avgPct1d)}`}>
                {formatPercent(data.summary.avgPct1d)}
              </div>
            </div>
            <div className="sw-constituents-stat">
              <div className="sw-constituents-stat-label">合计成交额</div>
              <div className="sw-constituents-stat-value">
                {formatNumber(data.summary.amount)}
                <small> 亿</small>
              </div>
            </div>
          </div>

          <div className="sw-constituents-distribution">
            <div className="sw-constituents-distribution-head">
              <span>涨跌分布</span>
              <small>按当日涨跌幅分组</small>
            </div>
            <div className="sw-constituents-bar" role="img" aria-label="成分股当日涨跌分布">
              {distributionTotal > 0 && data.summary.distribution.map((item, index) => (
                item.count > 0 ? (
                  <span
                    key={item.label}
                    className="sw-constituents-bar-segment"
                    style={{
                      flexGrow: item.count,
                      background: DISTRIBUTION_COLORS[index % DISTRIBUTION_COLORS.length]
                    }}
                  />
                ) : null
              ))}
            </div>
            <div className="sw-constituents-distribution-legend">
              {data.summary.distribution.map((item, index) => (
                <span key={item.label}>
                  <i style={{ background: DISTRIBUTION_COLORS[index % DISTRIBUTION_COLORS.length] }} />
                  {item.label}
                  <b>{item.count}</b>
                </span>
              ))}
            </div>
          </div>

          <div className="sw-constituents-toolbar">
            <div className="sw-constituents-tabs" role="tablist" aria-label="成分股筛选">
              {[
                { key: 'all', label: `全部 ${data.stocks.length}` },
                { key: 'up', label: `上涨 ${data.summary.up}` },
                { key: 'down', label: `下跌 ${data.summary.down}` }
              ].map((item) => (
                <button
                  key={item.key}
                  type="button"
                  role="tab"
                  aria-selected={filter === item.key}
                  className={`sw-constituents-tab${filter === item.key ? ' is-active' : ''}`}
                  onClick={() => setFilter(item.key)}
                >
                  {item.label}
                </button>
              ))}
            </div>
            <Search
              allowClear
              size="small"
              className="sw-constituents-search"
              placeholder="搜索代码 / 名称"
              prefix={<SearchOutlined />}
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
          </div>

          <div className="sw-constituents-table-wrap">
            {!filtered.length ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="没有匹配的成分股" />
            ) : (
              <table className="sw-constituents-table">
                <colgroup>
                  <col style={{ width: 64 }} />
                  <col />
                  <col style={{ width: 68 }} />
                  <col style={{ width: 76 }} />
                  <col style={{ width: 72 }} />
                  <col style={{ width: 72 }} />
                  <col style={{ width: 84 }} />
                </colgroup>
                <thead>
                  <tr>
                    {COLUMNS.map((column) => (
                      <th key={column.key} className={column.align === 'right' ? 'is-right' : ''}>
                        <button
                          type="button"
                          className={`sw-constituents-sort${sort?.key === column.key ? ' is-active' : ''}`}
                          aria-label={`按${column.label}排序`}
                          onClick={() => toggleSort(column.key)}
                        >
                          {column.label}
                          <i aria-hidden="true">
                            {sort?.key === column.key ? (sort.direction === 'asc' ? '↑' : '↓') : '↕'}
                          </i>
                        </button>
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {groupedMode ? (
                    <>
                      {renderGroupRow('gains', '领涨', grouped.gains, 'is-up')}
                      {grouped.gains.map(renderStockRow)}
                      {renderGroupRow('losses', '领跌', grouped.losses, 'is-down')}
                      {grouped.losses.map(renderStockRow)}
                      {renderGroupRow('flats', '平盘', grouped.flats)}
                      {grouped.flats.map(renderStockRow)}
                      {renderGroupRow('unavailable', '无当日行情', grouped.unavailable)}
                      {grouped.unavailable.map(renderStockRow)}
                    </>
                  ) : (
                    flatRows.map(renderStockRow)
                  )}
                </tbody>
              </table>
            )}
          </div>

          <div className="sw-constituents-note">
            当日涨跌幅 = 当日收盘价 / 上一交易日收盘价 - 1；5 日 / 20 日涨跌幅按个股交易日下标回看。
            停牌、当日缺少行情或历史不足时显示 --，不参与上涨 / 下跌家数统计。
            行业成分股取当前快照，历史回溯含前视偏差。
          </div>
        </div>
      )}
    </Drawer>
  );
}
