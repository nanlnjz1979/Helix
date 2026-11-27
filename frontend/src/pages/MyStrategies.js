import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Pagination, Popconfirm, Select, Space } from 'antd';
import {
  PlusOutlined,
  CopyOutlined,
  TableOutlined,
  ReloadOutlined,
  DeleteOutlined,
  CalendarOutlined
} from '@ant-design/icons';
import { typedStrategyClient } from '../services/typedHelixApi';
import { useNavigate } from 'react-router-dom';
import './myStrategies.css';

const PAGE_SIZE = 9;
const CARD_EXIT_DURATION_MS = 200;

const statusLabels = {
  draft: '草稿',
  active: '已启用',
  archived: '已归档'
};

const statusFilters = [
  { key: 'all', label: '全部' },
  { key: 'draft', label: '草稿' },
  { key: 'active', label: '已启用' },
  { key: 'archived', label: '已归档' }
];

const sortOptions = [
  { value: 'updatedAt', label: '最近更新' },
  { value: 'lastBacktestAt', label: '最近回测' },
  { value: 'lastTotalReturn', label: '回测收益' }
];

export const formatDateTime = (dateString) => {
  if (!dateString) return '--';
  const date = new Date(dateString);
  if (Number.isNaN(date.getTime())) return '--';
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: 'numeric',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false
  });
};

export const formatPercent = (value) => {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '--';
  return `${(Number(value) * 100).toFixed(2)}%`;
};

const parseDateOnly = (value) => {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(value || ''));
  if (!match) return null;
  const [, year, month, day] = match.map(Number);
  const date = new Date(Date.UTC(year, month - 1, day));
  if (date.getUTCFullYear() !== year || date.getUTCMonth() !== month - 1 || date.getUTCDate() !== day) {
    return null;
  }
  return date;
};

export const formatBacktestDateRange = (startDate, endDate) => {
  const start = parseDateOnly(startDate);
  const end = parseDateOnly(endDate);
  if (!start || !end || end < start) return null;
  return `${String(startDate).replaceAll('-', '/')} – ${String(endDate).replaceAll('-', '/')}`;
};

export const formatBacktestDuration = (startDate, endDate) => {
  const start = parseDateOnly(startDate);
  const end = parseDateOnly(endDate);
  if (!start || !end || end < start) return null;
  return `${((end.getTime() - start.getTime()) / 86400000 / 365.25).toFixed(1)} 年`;
};

export const signedTone = (value) => {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return 'empty';
  const number = Number(value);
  if (number > 0) return 'up';
  if (number < 0) return 'down';
  return '';
};

/**
 * 回撤专用色调：中性色，不参与红涨绿跌。
 *
 * 回撤是「幅度」而不是「方向」——它衡量的是净值从高点跌下来有多深，不回答
 * 「涨了还是跌了」。两种方向色都不适合它：
 * - 走方向色（down）：红涨绿跌下回撤恒为负，会显示成绿色，读起来像「在涨」；
 * - 走 danger 色：深色主题下 --hx-danger 与 --hx-rise 同为 #ff7875，
 *   卡片里「回测收益 / 最大回撤 / 年化收益」三个数字会是一片红，失去区分。
 *
 * 中性色下负号本身已说明方向，颜色只表达「这是一个风险幅度数字」。
 */
export const drawdownTone = (value) => (
  value === null || value === undefined || Number.isNaN(Number(value)) ? 'empty' : 'neutral'
);

const timestamp = (value) => {
  if (!value) return 0;
  const time = new Date(value).getTime();
  return Number.isNaN(time) ? 0 : time;
};

export const sortStrategies = (items, sortBy) => {
  const next = [...items];
  next.sort((left, right) => {
    if (sortBy === 'lastTotalReturn') {
      const leftValue = left.lastTotalReturn;
      const rightValue = right.lastTotalReturn;
      const leftMissing = leftValue === null || leftValue === undefined || Number.isNaN(Number(leftValue));
      const rightMissing = rightValue === null || rightValue === undefined || Number.isNaN(Number(rightValue));
      if (leftMissing && rightMissing) return timestamp(right.updatedAt) - timestamp(left.updatedAt);
      if (leftMissing) return 1;
      if (rightMissing) return -1;
      return Number(rightValue) - Number(leftValue);
    }
    if (sortBy === 'lastBacktestAt') {
      return timestamp(right.lastBacktestAt) - timestamp(left.lastBacktestAt)
        || timestamp(right.updatedAt) - timestamp(left.updatedAt);
    }
    return timestamp(right.updatedAt) - timestamp(left.updatedAt)
      || String(left.name || '').localeCompare(String(right.name || ''), 'zh-CN');
  });
  return next;
};

const StrategyBacktestContext = ({ strategy }) => {
  const dateRange = formatBacktestDateRange(
    strategy.lastBacktestStartDate,
    strategy.lastBacktestEndDate
  );
  const duration = formatBacktestDuration(
    strategy.lastBacktestStartDate,
    strategy.lastBacktestEndDate
  );
  const datasetVersion = strategy.lastBacktestDatasetVersion
    ? `数据集 ${strategy.lastBacktestDatasetVersion}`
    : null;
  const strategyVersion = Number.isInteger(strategy.lastBacktestStrategyVersionNo)
    ? `基于 v${strategy.lastBacktestStrategyVersionNo}`
    : null;

  if (!dateRange && !duration && !datasetVersion && !strategyVersion) return null;

  return (
    <div className="ms-backtest-context" aria-label="最近成功回测口径">
      {dateRange && (
        <span className="ms-backtest-range">
          <CalendarOutlined aria-hidden="true" />
          {dateRange}
        </span>
      )}
      {duration && <span className="ms-backtest-context-item">{duration}</span>}
      {datasetVersion && <span className="ms-backtest-context-item">{datasetVersion}</span>}
      {strategyVersion && <span className="ms-backtest-context-item">{strategyVersion}</span>}
    </div>
  );
};

const MyStrategies = () => {
  const [strategies, setStrategies] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [deleteError, setDeleteError] = useState(null);
  const [deletingStrategyId, setDeletingStrategyId] = useState(null);
  const [exitingStrategyIds, setExitingStrategyIds] = useState(() => new Set());
  const [statusFilter, setStatusFilter] = useState('all');
  const [sortBy, setSortBy] = useState('updatedAt');
  const [page, setPage] = useState(1);
  const removalTimers = useRef(new Map());
  const navigate = useNavigate();

  const loadStrategies = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await typedStrategyClient.list();
      setStrategies(Array.isArray(response?.items) ? response.items : []);
    } catch (requestError) {
      console.error('获取策略列表失败:', requestError);
      setError(requestError instanceof Error ? requestError.message : '暂时无法加载策略列表');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadStrategies();
  }, [loadStrategies]);

  useEffect(() => () => {
    removalTimers.current.forEach((timer) => window.clearTimeout(timer));
  }, []);

  const filteredStrategies = useMemo(() => {
    const scoped = statusFilter === 'all'
      ? strategies
      : strategies.filter((strategy) => strategy.status === statusFilter);
    return sortStrategies(scoped, sortBy);
  }, [sortBy, statusFilter, strategies]);

  useEffect(() => {
    setPage(1);
  }, [statusFilter, sortBy, strategies]);

  useEffect(() => {
    const pageCount = Math.max(1, Math.ceil(filteredStrategies.length / PAGE_SIZE) || 1);
    if (page > pageCount) setPage(pageCount);
  }, [filteredStrategies.length, page]);

  const pageItems = useMemo(() => {
    const start = (page - 1) * PAGE_SIZE;
    return filteredStrategies.slice(start, start + PAGE_SIZE);
  }, [filteredStrategies, page]);

  const handleRunBacktest = (strategyId) => {
    navigate('/backtest', { state: { strategyId } });
  };

  const handleDeleteStrategy = async (strategy) => {
    setDeleteError(null);
    setDeletingStrategyId(strategy.id);
    try {
      await typedStrategyClient.delete(strategy.id);
      setExitingStrategyIds((current) => new Set(current).add(strategy.id));
      const reducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
      await new Promise((resolve) => {
        const timer = window.setTimeout(() => {
          removalTimers.current.delete(strategy.id);
          setStrategies((current) => current.filter((item) => item.id !== strategy.id));
          setExitingStrategyIds((current) => {
            const next = new Set(current);
            next.delete(strategy.id);
            return next;
          });
          resolve();
        }, reducedMotion ? 0 : CARD_EXIT_DURATION_MS);
        removalTimers.current.set(strategy.id, timer);
      });
    } catch (requestError) {
      setDeleteError(requestError instanceof Error ? requestError.message : '暂时无法删除策略');
    } finally {
      setDeletingStrategyId(null);
    }
  };

  return (
    <div className="ms-page">
      <div className="ms-toolbar">
        <header className="ms-heading">
          <h1>我的策略</h1>
          <p>管理草稿与已启用策略，直接发起回测，或发布为模板。</p>
        </header>
        <div className="ms-actions">
          <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/strategy/create')}>
            新建策略
          </Button>
          <Button type="default" icon={<CopyOutlined />} onClick={() => navigate('/strategy/clone')}>
            从模板克隆
          </Button>
          <Button type="text" className="ms-link-btn" icon={<TableOutlined />} onClick={() => navigate('/strategy')}>
            交易策略总览
          </Button>
        </div>
      </div>

      {deleteError && (
        <div className="ms-alert">
          <Alert
            type="error"
            showIcon
            closable
            message="策略删除失败"
            description={deleteError}
            onClose={() => setDeleteError(null)}
          />
        </div>
      )}

      {error ? (
        <div className="ms-alert">
          <Alert
            type="error"
            showIcon
            message="策略列表加载失败"
            description={error}
            action={<Button icon={<ReloadOutlined />} onClick={loadStrategies}>重试</Button>}
          />
        </div>
      ) : loading ? (
        <div className="ms-skeleton" aria-busy="true" aria-label="策略列表加载中">
          <div className="ms-skeleton-line" />
          <div className="ms-skeleton-line" />
          <div className="ms-skeleton-line" />
          <div className="ms-skeleton-line" />
        </div>
      ) : strategies.length === 0 ? (
        <div className="ms-empty">
          <h2>暂无策略</h2>
          <p>先新建一个策略，或从模板库克隆后再回测。</p>
          <Space>
            <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/strategy/create')}>新建策略</Button>
            <Button icon={<CopyOutlined />} onClick={() => navigate('/strategy/clone')}>从模板克隆</Button>
          </Space>
        </div>
      ) : (
        <>
          <div className="ms-controls">
            <div className="ms-filters" role="tablist" aria-label="按状态筛选">
              {statusFilters.map((filter) => (
                <button
                  key={filter.key}
                  type="button"
                  role="tab"
                  aria-selected={statusFilter === filter.key}
                  className={`ms-filter${statusFilter === filter.key ? ' active' : ''}`}
                  onClick={() => setStatusFilter(filter.key)}
                >
                  {filter.label}
                  <span>
                    {filter.key === 'all'
                      ? strategies.length
                      : strategies.filter((strategy) => strategy.status === filter.key).length}
                  </span>
                </button>
              ))}
            </div>
            <div className="ms-sort">
              <span>排序</span>
              <Select
                value={sortBy}
                onChange={setSortBy}
                options={sortOptions}
                popupMatchSelectWidth={false}
                aria-label="策略排序"
              />
            </div>
          </div>

          {filteredStrategies.length === 0 ? (
            <div className="ms-empty compact">
              <h2>没有符合条件的策略</h2>
              <p>换一个状态筛选，或清空条件后再看全部策略。</p>
              <Button onClick={() => setStatusFilter('all')}>查看全部</Button>
            </div>
          ) : (
            <>
              <div className="ms-grid">
                {pageItems.map((strategy) => (
                  <article
                    className={`ms-card${exitingStrategyIds.has(strategy.id) ? ' ms-card--exiting' : ''}`}
                    key={strategy.id}
                  >
                    <div
                      className="ms-card-body"
                      role="link"
                      tabIndex={0}
                      aria-label={`查看策略 ${strategy.name}`}
                      onClick={() => navigate(`/strategy/edit/${strategy.id}`)}
                      onKeyDown={(event) => {
                        if (event.key === 'Enter') navigate(`/strategy/edit/${strategy.id}`);
                      }}
                    >
                      <div className="ms-card-top">
                        <div className="ms-card-title">
                          <h2 title={strategy.name}>{strategy.name}</h2>
                          <div className="ms-card-categories" aria-label="策略分类">
                            {Array.isArray(strategy.categories) && strategy.categories.length > 0
                              ? strategy.categories.map((category) => (
                                <span className="ms-card-cat" key={category.id}>{category.name}</span>
                              ))
                              : <span className="ms-card-cat empty">未分类</span>}
                          </div>
                        </div>
                        <span className={`ms-status ${strategy.status || ''}`}>
                          {statusLabels[strategy.status] || '未知状态'}
                        </span>
                      </div>

                      <p className="ms-card-desc">{strategy.description || '暂无策略描述'}</p>

                      <StrategyBacktestContext strategy={strategy} />

                      <div aria-label="回测指标" className="ms-metrics">
                        {[
                          ['回测收益', strategy.lastTotalReturn, signedTone],
                          ['最大回撤', strategy.lastMaxDrawdown, drawdownTone],
                          ['年化收益', strategy.lastAnnualizedReturn, signedTone]
                        ].map(([label, value, tone]) => (
                          <div className="ms-metric" key={label}>
                            <b className={tone(value)}>{formatPercent(value)}</b>
                            <span>{label}</span>
                          </div>
                        ))}
                      </div>

                      <div className="ms-meta">
                        <div>
                          <span>上次回测</span>
                          <strong>{formatDateTime(strategy.lastBacktestAt)}</strong>
                        </div>
                        <div>
                          <span>更新时间</span>
                          <strong>{formatDateTime(strategy.updatedAt)}</strong>
                        </div>
                      </div>
                    </div>

                    <div className="ms-card-actions">
                      <Button type="primary" onClick={() => handleRunBacktest(strategy.id)}>
                        运行回测
                      </Button>
                      <Button
                        type="default"
                        disabled={!strategy.lastSuccessfulRunId}
                        onClick={() => navigate(`/backtests/${encodeURIComponent(strategy.lastSuccessfulRunId)}/result`)}
                      >
                        回测结果
                      </Button>
                      <Button type="default" onClick={() => navigate(`/my-templates/new?strategyId=${encodeURIComponent(strategy.id)}`)}>
                        发布为模板
                      </Button>
                      <Popconfirm
                        title="删除策略？"
                        description="历史回测结果会保留，但删除后不能继续新建回测或重试。"
                        okText="确认删除"
                        cancelText="取消"
                        okButtonProps={{ danger: true, loading: deletingStrategyId === strategy.id }}
                        onConfirm={() => handleDeleteStrategy(strategy)}
                      >
                        <Button
                          type="default"
                          danger
                          icon={<DeleteOutlined />}
                          className="ms-delete-button"
                          aria-label={`删除策略 ${strategy.name}`}
                          title="删除策略"
                          loading={deletingStrategyId === strategy.id}
                        />
                      </Popconfirm>
                    </div>
                  </article>
                ))}
              </div>

              <div className="ms-footer">
                <span className="ms-count">共 {filteredStrategies.length} 个策略</span>
                {filteredStrategies.length > PAGE_SIZE && (
                  <Pagination
                    current={page}
                    pageSize={PAGE_SIZE}
                    total={filteredStrategies.length}
                    onChange={setPage}
                    showSizeChanger={false}
                    size="small"
                  />
                )}
              </div>
            </>
          )}
        </>
      )}
    </div>
  );
};

export default MyStrategies;
