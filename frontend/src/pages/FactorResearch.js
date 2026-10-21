import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import dayjs from 'dayjs';
import { Alert, Button, Collapse, Empty, Input, Modal, Progress, Select, TreeSelect, Space, Statistic, InputNumber, Tabs, Tag, Tooltip, Typography, message } from 'antd';
import Table from '../components/SkeletonTable';
import { ReloadOutlined, PlayCircleOutlined, PlusOutlined, StopOutlined, QuestionCircleOutlined, WarningOutlined, CheckCircleOutlined, CodeOutlined } from '@ant-design/icons';
import ReactECharts from 'echarts-for-react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { typedDatasetClient, typedFactorResearchClient, typedStrategyClient } from '../services/typedHelixApi';
import { parseFactorExpression } from './factorExpression';
import { FACTOR_STRATEGY_ENTRY_POINT, generateFactorStrategyCode } from './factorStrategyCode';
import './FactorResearch.css';

const { Text, Title } = Typography;
const ACTIVE = new Set(['created', 'queued', 'running', 'cancelling']);
const STATUS_LABELS = {
  created: '已创建', queued: '排队中', running: '计算中', cancelling: '取消中',
  succeeded: '已完成', failed: '失败', cancelled: '已取消'
};
const STATUS_COLORS = { queued: 'blue', running: 'processing', succeeded: 'success', failed: 'error', cancelled: 'default', cancelling: 'orange' };
const CATEGORY_LABELS = {
  trend: '趋势', reversal: '反转', volatility: '波动', liquidity: '成交与流动性', size: '规模', other: '其他'
};
const CATEGORY_OPTIONS = [{ value: 'all', label: '全部分类' }, ...Object.entries(CATEGORY_LABELS).map(([value, label]) => ({ value, label }))];
const SOURCE_OPTIONS = [{ value: 'all', label: '全部来源' }, { value: 'builtin', label: '内置' }, { value: 'custom', label: '我的因子' }];
const BUILTIN_EXPRESSION = {
  momentum_20: 'close / lag(close, 20) - 1', momentum_60: 'close / lag(close, 60) - 1',
  reversal_1: '-returns', reversal_5: '-(close / lag(close, 5) - 1)',
  volatility_20: 'rolling_std(returns, 20)', avg_amount_20: 'rolling_mean(amount, 20)',
  avg_turnover_20: 'rolling_mean(turnover, 20)'
};
const INDEX_UNIVERSES = [
  { value: '000300', label: '沪深 300' },
  { value: '000016', label: '上证 50' },
  { value: '000905', label: '中证 500' },
  { value: '000852', label: '中证 1000' }
];

function errorText(error) {
  return error?.response?.data?.message || error?.response?.data?.code || error?.message || '请求失败，请稍后重试';
}

function percent(value, digits = 2) {
  const numeric = Number(value);
  return value === null || value === undefined || !Number.isFinite(numeric) ? '--' : `${(numeric * 100).toFixed(digits)}%`;
}

function metric(result, key, subKey = 'mean') {
  return result?.summary?.[key]?.[subKey];
}

// 查询时间：后端返回 ISO（UTC），转成本地可读格式
function formatTimestamp(value) {
  if (!value) return '--';
  const parsed = dayjs(value);
  return parsed.isValid() ? parsed.format('YYYY-MM-DD HH:mm:ss') : String(value);
}

function sampleDefinitionText(result) {
  const period = result?.parameters?.forwardPeriod;
  const holding = period ? `持有 ${period} 个交易日` : '按设置的前瞻周期';
  return `统计仅纳入同时有有效因子值与完整前瞻收益的股票；收益从次日开盘起算，${holding}。`;
}

const WARNING_TITLES = {
  CURRENT_INDEX_MEMBERSHIP_LOOKAHEAD: '当前指数成分回看历史',
  SURVIVORSHIP_BIAS: '存在幸存者偏差',
  CURRENT_VIEW_MUTABLE: '数据源可能更新',
  A_SHARE_CONSTRAINTS_INCOMPLETE: '未模拟完整交易限制'
};

const ADJUSTMENT_LABELS = { none: '不复权', qfq: '前复权', hfq: '后复权' };

// 本次运行的评价参数摘要（日期区间 / 前瞻周期 / 分组 / 复权）
function runParameterText(result) {
  const params = result?.parameters || {};
  const range = params.dateRange || {};
  const parts = [];
  if (range.start || range.end) parts.push(`${range.start || '--'} ~ ${range.end || '--'}`);
  if (params.forwardPeriod != null) parts.push(`前瞻 ${params.forwardPeriod} 个交易日`);
  const quantiles = params.preprocessing?.quantiles;
  if (quantiles) parts.push(`${quantiles} 组`);
  if (params.rebalanceFrequency) parts.push(`${{ daily: '每日', weekly: '每周', monthly: '每月' }[params.rebalanceFrequency] || params.rebalanceFrequency}调仓`);
  if (params.holdingCount != null) parts.push(`前 ${params.holdingCount} 只`);
  if (params.adjustmentMode) parts.push(ADJUSTMENT_LABELS[params.adjustmentMode] || params.adjustmentMode);
  return parts.join(' · ');
}

function defaultRange(dataset) {
  if (!dataset?.coverageEnd) return { startDate: '', endDate: '' };
  const end = new Date(`${dataset.coverageEnd}T00:00:00Z`);
  const start = new Date(end);
  start.setUTCDate(start.getUTCDate() - 364);
  const startText = start.toISOString().slice(0, 10);
  return { startDate: startText < dataset.coverageStart ? dataset.coverageStart : startText, endDate: dataset.coverageEnd };
}

function factorKey(factor) { return factor?.factorId || factor?.factor_id || factor?.versionId; }
function normalizeFactorCategory(factor) { return factor?.category === 'custom' || !factor?.category ? 'other' : factor.category; }

export function buildFactorSelectionTree(factors) {
  return Object.entries(CATEGORY_LABELS).map(([category, label]) => ({
    title: label,
    value: `category:${category}`,
    selectable: false,
    children: factors.filter((factor) => normalizeFactorCategory(factor) === category).map((factor) => ({
      title: `${factor.name || factor.slug} · ${factor.isBuiltin ? '内置' : '我的'}`,
      value: factorKey(factor),
      selectable: true
    }))
  })).filter((category) => category.children.length > 0);
}

function normalizePortfolioSnapshot(snapshot) {
  if (!snapshot) return null;
  const factor = snapshot.factor || {};
  return {
    ...snapshot,
    factorVersionId: snapshot.factorVersionId || factor.versionId,
    factorHash: snapshot.factorHash || factor.contentHash || factor.hash,
    expression: snapshot.expression || factor.expression,
    direction: snapshot.direction || factor.direction
  };
}

export function matchesPortfolioSnapshot(run) {
  const snapshot = run?.requestSnapshot;
  // The factor-research contract keeps factor metadata under `factor`; accept
  // the flattened shape as a compatibility fallback for older snapshots.
  const normalized = normalizePortfolioSnapshot(snapshot);
  return run?.analysisType === 'portfolio_backtest'
    && run?.status === 'succeeded'
    && Boolean(normalized)
    && Boolean(run.runId && run.factorVersionId && run.factorHash)
    && normalized.runId === run.runId
    && normalized.factorVersionId === run.factorVersionId
    && normalized.factorHash === run.factorHash
    && Boolean(normalized.expression && ['ascending', 'descending'].includes(normalized.direction)
      && normalized.dataset?.id && normalized.dataset?.version
      && normalized.dateRange?.start && normalized.dateRange?.end
      && (normalized.universe?.type === 'all_observed_symbols'
        || (normalized.universe?.type === 'index' && normalized.universe?.indexCode))
      && ['daily', 'weekly', 'monthly'].includes(normalized.portfolio?.rebalanceFrequency)
      && Number.isInteger(normalized.portfolio?.holdingCount) && normalized.portfolio.holdingCount >= 1
      && normalized.portfolio.holdingCount <= 200 && normalized.portfolio.weighting === 'equal');
}

export default function FactorResearch() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const [activeTab, setActiveTab] = useState(searchParams.has('runId') ? 'evaluation' : 'library');
  const [factors, setFactors] = useState([]);
  const [datasets, setDatasets] = useState([]);
  const [runs, setRuns] = useState([]);
  const [selectedRun, setSelectedRun] = useState(null);
  const [result, setResult] = useState(null);
  const [loadState, setLoadState] = useState({ loading: true, error: null });
  const [actionError, setActionError] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const [cancelTarget, setCancelTarget] = useState(null);
  const [factorName, setFactorName] = useState('');
  const [factorDescription, setFactorDescription] = useState('');
  const [factorSource, setFactorSource] = useState('');
  const [factorDirection, setFactorDirection] = useState('descending');
  const [factorCategory, setFactorCategory] = useState('other');
  const [factorError, setFactorError] = useState(null);
  const [librarySearch, setLibrarySearch] = useState('');
  const [libraryCategory, setLibraryCategory] = useState('all');
  const [librarySource, setLibrarySource] = useState('all');
  const [selectedFactorId, setSelectedFactorId] = useState(null);
  const [selectedDatasetKey, setSelectedDatasetKey] = useState(null);
  const [evaluation, setEvaluation] = useState({ startDate: '', endDate: '', forwardPeriod: 5, adjustmentMode: 'none', quantiles: 5, indexCode: '000300' });
  const [portfolio, setPortfolio] = useState({ startDate: '', endDate: '', rebalanceFrequency: 'monthly', holdingCount: 30 });
  const [strategyModalOpen, setStrategyModalOpen] = useState(false);
  const [strategyName, setStrategyName] = useState('');
  const [strategyCode, setStrategyCode] = useState('');
  const [strategySaveError, setStrategySaveError] = useState(null);
  const [savedStrategy, setSavedStrategy] = useState(null);
  const [savingStrategy, setSavingStrategy] = useState(false);

  const load = useCallback(async () => {
    setLoadState({ loading: true, error: null });
    try {
      const [factorRows, datasetResponse, runRows] = await Promise.all([
        typedFactorResearchClient.listFactors(), typedDatasetClient.listReady(), typedFactorResearchClient.listRuns()
      ]);
      const visibleFactors = Array.isArray(factorRows) ? factorRows : [];
      const visibleDatasets = Array.isArray(datasetResponse?.items) ? datasetResponse.items : [];
      const visibleRuns = Array.isArray(runRows) ? runRows : [];
      setFactors(visibleFactors);
      setDatasets(visibleDatasets.filter((dataset) => dataset.qualityStatus === 'ready'));
      setRuns(visibleRuns);
      if (!selectedFactorId && visibleFactors.length) setSelectedFactorId(factorKey(visibleFactors[0]));
      if (!selectedDatasetKey && visibleDatasets.length) {
        const dataset = visibleDatasets.find((item) => item.qualityStatus === 'ready');
        if (dataset) {
          setSelectedDatasetKey(`${dataset.id}:${dataset.version}`);
          setEvaluation((current) => ({ ...current, ...defaultRange(dataset) }));
          setPortfolio((current) => ({ ...current, ...defaultRange(dataset) }));
        }
      }
      setLoadState({ loading: false, error: null });
    } catch (error) {
      setLoadState({ loading: false, error });
    }
  }, [selectedDatasetKey, selectedFactorId]);

  useEffect(() => { load(); }, [load]);

  const selectedFactor = useMemo(() => factors.find((factor) => factorKey(factor) === selectedFactorId), [factors, selectedFactorId]);
  const factorTree = useMemo(() => buildFactorSelectionTree(factors), [factors]);
  const selectedDataset = useMemo(() => datasets.find((dataset) => `${dataset.id}:${dataset.version}` === selectedDatasetKey), [datasets, selectedDatasetKey]);
  const filteredFactors = useMemo(() => {
    const query = librarySearch.trim().toLowerCase();
    return factors.filter((factor) => {
      const category = normalizeFactorCategory(factor);
      const source = factor.isBuiltin ? 'builtin' : 'custom';
      const searchable = [factor.name, factor.slug, factor.description, factorKey(factor)].filter(Boolean).join(' ').toLowerCase();
      return (!query || searchable.includes(query))
        && (libraryCategory === 'all' || category === libraryCategory)
        && (librarySource === 'all' || source === librarySource);
    });
  }, [factors, libraryCategory, librarySearch, librarySource]);

  // 运行详情请求序号：快速切换运行、或轮询与手动刷新重叠时，
  // 先发出的慢响应不能把后选中的运行覆盖掉。
  const runRequest = useRef(0);

  const refreshRun = useCallback(async (runId) => {
    const requestId = ++runRequest.current;
    const isCurrent = () => requestId === runRequest.current;
    try {
      const run = await typedFactorResearchClient.getRun(runId);
      if (!isCurrent()) return null;
      setSelectedRun(run);
      if (run.analysisType === 'portfolio_backtest') setActiveTab('portfolio');
      else setActiveTab('evaluation');
      setRuns((current) => [run, ...current.filter((item) => item.runId !== run.runId)]);
      if (run.status === 'succeeded') {
        const report = await typedFactorResearchClient.getResult(runId);
        if (!isCurrent()) return run;
        setResult(report);
      } else if (!ACTIVE.has(run.status)) setResult(null);
      return run;
    } catch (error) {
      if (isCurrent()) setActionError(error);
      return null;
    }
  }, []);

  useEffect(() => {
    const runId = searchParams.get('runId');
    if (runId && runId !== selectedRun?.runId) refreshRun(runId);
  }, [refreshRun, searchParams, selectedRun?.runId]);

  useEffect(() => {
    if (!selectedRun?.runId || !ACTIVE.has(selectedRun.status)) return undefined;
    let stopped = false;
    let timer;
    const poll = async () => {
      const run = await refreshRun(selectedRun.runId);
      if (!stopped && (!run || ACTIVE.has(run.status))) {
        timer = window.setTimeout(poll, 3000);
      }
    };
    timer = window.setTimeout(poll, 3000);
    return () => {
      stopped = true;
      window.clearTimeout(timer);
    };
  }, [refreshRun, selectedRun?.runId, selectedRun?.status]);

  const chooseRun = async (run) => {
    setActionError(null);
    // 主动换运行：作废所有在途的详情请求，免得它们回来时把这次选择覆盖掉。
    const requestId = ++runRequest.current;
    setSelectedRun(run);
    setActiveTab(run.analysisType === 'portfolio_backtest' ? 'portfolio' : 'evaluation');
    setResult(null);
    setSearchParams({ runId: run.runId });
    if (run.status === 'succeeded') {
      try {
        const report = await typedFactorResearchClient.getResult(run.runId);
        if (requestId === runRequest.current) setResult(report);
      } catch (error) {
        if (requestId === runRequest.current) setActionError(error);
      }
    } else if (ACTIVE.has(run.status)) await refreshRun(run.runId);
  };

  const submitPortfolioBacktest = async (event) => {
    event.preventDefault();
    setActionError(null);
    if (!selectedFactor?.versionId || !selectedDataset) {
      setActionError(new Error('请选择因子和数据集'));
      return;
    }
    if (!portfolio.startDate || !portfolio.endDate || portfolio.startDate > portfolio.endDate) {
      setActionError(new Error('请设置有效的回测日期范围'));
      return;
    }
    if (portfolio.startDate < selectedDataset.coverageStart || portfolio.endDate > selectedDataset.coverageEnd) {
      setActionError(new Error('回测日期必须位于数据集覆盖范围内'));
      return;
    }
    setSubmitting(true);
    try {
      const run = await typedFactorResearchClient.createPortfolioRun({
        factorVersionId: selectedFactor.versionId,
        datasetId: selectedDataset.id,
        datasetVersion: selectedDataset.version,
        startDate: portfolio.startDate,
        endDate: portfolio.endDate,
        adjustmentMode: selectedDataset.adjustmentMode,
        rebalanceFrequency: portfolio.rebalanceFrequency,
        holdingCount: Number(portfolio.holdingCount),
        weighting: 'equal',
        benchmark: '000300'
      }, globalThis.crypto?.randomUUID?.() || `portfolio-${Date.now()}-${Math.random().toString(36).slice(2)}`);
      await load();
      setSelectedRun(run);
      setResult(null);
      setActiveTab('portfolio');
      setSearchParams({ runId: run.runId });
      message.success('组合回测已提交');
    } catch (error) {
      setActionError(error);
    } finally { setSubmitting(false); }
  };

  const submitEvaluation = async (event) => {
    event.preventDefault();
    setActionError(null);
    if (!selectedFactor?.versionId || !selectedDataset) {
      setActionError(new Error('请选择因子和数据集'));
      return;
    }
    if (!evaluation.startDate || !evaluation.endDate || evaluation.startDate > evaluation.endDate) {
      setActionError(new Error('请设置有效的评价日期范围'));
      return;
    }
    if (evaluation.startDate < selectedDataset.coverageStart || evaluation.endDate > selectedDataset.coverageEnd) {
      setActionError(new Error('评价日期必须位于数据集覆盖范围内'));
      return;
    }
    setSubmitting(true);
    try {
      const run = await typedFactorResearchClient.createRun({
        factorVersionId: selectedFactor.versionId,
        datasetId: selectedDataset.id,
        datasetVersion: selectedDataset.version,
        universe: { type: 'index', indexCode: evaluation.indexCode },
        startDate: evaluation.startDate,
        endDate: evaluation.endDate,
        forwardPeriod: Number(evaluation.forwardPeriod),
        adjustmentMode: selectedDataset.adjustmentMode,
        preprocessing: { quantiles: Number(evaluation.quantiles) }
      }, globalThis.crypto?.randomUUID?.() || `factor-${Date.now()}-${Math.random().toString(36).slice(2)}`);
      await load();
      setSelectedRun(run);
      setResult(null);
      setSearchParams({ runId: run.runId });
      message.success('因子评价已提交');
    } catch (error) {
      setActionError(error);
    } finally { setSubmitting(false); }
  };

  const saveFactor = async (event) => {
    event.preventDefault();
    setFactorError(null);
    try {
      const expression = parseFactorExpression(factorSource);
      const saved = await typedFactorResearchClient.createFactor({
        name: factorName.trim(), description: factorDescription.trim(), expression, direction: factorDirection, category: factorCategory
      });
      const latest = { ...saved, factorId: saved.factorId || saved.factor_id };
      setFactors((current) => [latest, ...current]);
      setSelectedFactorId(factorKey(latest));
      setFactorName(''); setFactorDescription(''); setFactorSource(''); setFactorCategory('other');
      message.success('因子已添加到因子库');
    } catch (error) { setFactorError(error); }
  };

  const openStrategyDraft = () => {
    if (!matchesPortfolioSnapshot(selectedRun)) return;
    try {
      const snapshot = normalizePortfolioSnapshot(selectedRun.requestSnapshot);
      setStrategyCode(generateFactorStrategyCode(snapshot));
      setStrategyName(`因子组合策略-${snapshot.factorVersionId}`.slice(0, 128));
      setStrategySaveError(null);
      setSavedStrategy(null);
      setStrategyModalOpen(true);
    } catch (error) {
      setActionError(error);
    }
  };

  const saveStrategyDraft = async () => {
    const name = strategyName.trim();
    if (!name) {
      setStrategySaveError(new Error('策略名称不能为空'));
      return;
    }
    const snapshot = normalizePortfolioSnapshot(selectedRun?.requestSnapshot);
    if (!matchesPortfolioSnapshot(selectedRun)) {
      setStrategySaveError(new Error('回测快照与运行记录不匹配，无法保存策略'));
      return;
    }
    setSavingStrategy(true);
    setStrategySaveError(null);
    try {
      const saved = await typedStrategyClient.create({
        name,
        description: `由因子组合回测 ${selectedRun.runId} 生成。回测报告为毛收益；策略回测需另行设置股票列表、交易成本与风控。`,
        code: strategyCode,
        parameters: {
          strategyEntryPoint: FACTOR_STRATEGY_ENTRY_POINT,
          factorBacktest: {
            runId: selectedRun.runId,
            factorVersionId: snapshot.factorVersionId,
            factorHash: snapshot.factorHash,
            direction: snapshot.direction,
            expression: snapshot.expression,
            dateRange: snapshot.dateRange,
            dataset: snapshot.dataset,
            universe: snapshot.universe,
            portfolio: snapshot.portfolio
          }
        }
      });
      setSavedStrategy(saved);
    } catch (error) {
      setStrategySaveError(error);
    } finally {
      setSavingStrategy(false);
    }
  };

  const cancelRun = async () => {
    if (!cancelTarget) return;
    try {
      const run = await typedFactorResearchClient.cancelRun(cancelTarget.runId);
      setSelectedRun(run);
      setRuns((current) => current.map((item) => item.runId === run.runId ? run : item));
      setCancelTarget(null);
    } catch (error) { setActionError(error); }
  };

  const factorColumns = [
    { title: '因子', dataIndex: 'name', key: 'name', render: (value, factor) => <Space direction="vertical" size={0}><Text strong>{value || factor.slug || factorKey(factor)}</Text><Text type="secondary">{factor.description || (factor.isBuiltin ? '平台内置行情因子' : '个人公式')}</Text></Space> },
    { title: '分类', dataIndex: 'category', key: 'category', render: (value) => <Tag>{CATEGORY_LABELS[value === 'custom' ? 'other' : value] || CATEGORY_LABELS.other}</Tag> },
    { title: '来源', dataIndex: 'isBuiltin', key: 'source', render: (value) => value ? <Tag color="blue">内置</Tag> : <Tag>我的因子</Tag> },
    { title: '方向', dataIndex: 'direction', key: 'direction', render: (value) => value === 'ascending' ? '低值优先' : '高值优先' },
    { title: '依赖字段', dataIndex: 'dependencies', key: 'dependencies', render: (value = []) => value.join(', ') }
  ];

  const runColumns = [
    { title: '运行', dataIndex: 'runId', key: 'runId', render: (value, run) => <Button type="link" onClick={() => chooseRun(run)}>{value}</Button> },
    { title: '类型', dataIndex: 'analysisType', key: 'analysisType', render: (value) => value === 'portfolio_backtest' ? '组合回测' : '因子评价' },
    { title: '状态', dataIndex: 'status', key: 'status', render: (value) => <Tag color={STATUS_COLORS[value]}>{STATUS_LABELS[value] || value}</Tag> },
    { title: '阶段', dataIndex: 'stage', key: 'stage' },
    { title: '进度', dataIndex: 'progress', key: 'progress', render: (value) => <Progress percent={Number(value || 0)} size="small" /> },
    { title: '操作', key: 'actions', render: (_, run) => <Button disabled={!ACTIVE.has(run.status)} icon={<StopOutlined />} onClick={() => setCancelTarget(run)}>取消</Button> }
  ];

  const series = Array.isArray(result?.series) ? result.series : [];
  const runParams = result ? runParameterText(result) : '';
  const chartOption = useMemo(() => ({
    color: ['#176B58', '#D48A24', '#3676B8'],
    tooltip: { trigger: 'axis', valueFormatter: (value) => percent(value) },
    legend: { data: ['IC', 'RankIC', '头尾组差'] },
    grid: { left: 52, right: 24, top: 38, bottom: 34 },
    xAxis: { type: 'category', data: series.map((row) => row.date), boundaryGap: false },
    yAxis: { type: 'value', axisLabel: { formatter: (value) => `${(Number(value) * 100).toFixed(0)}%` } },
    series: [
      { name: 'IC', type: 'line', showSymbol: false, data: series.map((row) => row.ic) },
      { name: 'RankIC', type: 'line', showSymbol: false, data: series.map((row) => row.rankIc) },
      { name: '头尾组差', type: 'line', showSymbol: false, data: series.map((row) => row.topBottomSpread) }
    ]
  }), [series]);

  const evaluationPanel = <div className="factor-evaluation-layout">
    <form className="factor-config" onSubmit={submitEvaluation}>
      <label>因子<TreeSelect aria-label="评价因子" value={selectedFactorId} onChange={setSelectedFactorId} treeData={factorTree} treeDefaultExpandAll showSearch treeNodeFilterProp="title" placeholder="选择因子" /></label>
      <label>数据集 / 版本<Select aria-label="数据集" value={selectedDatasetKey} onChange={(value) => {
        setSelectedDatasetKey(value);
        const dataset = datasets.find((item) => `${item.id}:${item.version}` === value);
        if (dataset) {
          setEvaluation((current) => ({ ...current, ...defaultRange(dataset), adjustmentMode: dataset.adjustmentMode }));
          setPortfolio((current) => ({ ...current, ...defaultRange(dataset) }));
        }
      }} options={datasets.map((dataset) => ({ value: `${dataset.id}:${dataset.version}`, label: `${dataset.displayName || dataset.id} · ${dataset.version} · ${dataset.adjustmentMode}` }))} /></label>
      <div className="factor-date-grid">
        <label>开始日期<input aria-label="开始日期" type="date" min={selectedDataset?.coverageStart} max={selectedDataset?.coverageEnd} value={evaluation.startDate} onChange={(event) => setEvaluation((current) => ({ ...current, startDate: event.target.value }))} /></label>
        <label>结束日期<input aria-label="结束日期" type="date" min={selectedDataset?.coverageStart} max={selectedDataset?.coverageEnd} value={evaluation.endDate} onChange={(event) => setEvaluation((current) => ({ ...current, endDate: event.target.value }))} /></label>
      </div>
      <div className="factor-date-grid">
        <label>前瞻周期<Select aria-label="前瞻周期" value={evaluation.forwardPeriod} onChange={(value) => setEvaluation((current) => ({ ...current, forwardPeriod: value }))} options={[1, 5, 20, 60].map((value) => ({ value, label: `${value} 个交易日` }))} /></label>
        <label>因子分组<Select aria-label="因子分组" value={evaluation.quantiles} onChange={(value) => setEvaluation((current) => ({ ...current, quantiles: value }))} options={[3, 5, 10].map((value) => ({ value, label: `${value} 组` }))} /></label>
      </div>
      <label>指数成分池<Select aria-label="指数成分池" value={evaluation.indexCode} onChange={(indexCode) => setEvaluation((current) => ({ ...current, indexCode }))} options={INDEX_UNIVERSES} /></label>
      <Text type="secondary">每次评价开始时读取当前指数成分，并固定用于整个评价区间；历史结果存在幸存者偏差。信号取当日收盘，收益从下一交易日开盘起算。</Text>
      <Button type="primary" htmlType="submit" icon={<PlayCircleOutlined />} loading={submitting} disabled={!factors.length || !datasets.length}>提交评价</Button>
    </form>
    <section className="factor-results" aria-label="因子评价结果">
      {selectedRun ? <>
        <div className="factor-report-section-heading">
          <Title level={5}>当前运行</Title>
          <Tag color={STATUS_COLORS[selectedRun.status]}>{STATUS_LABELS[selectedRun.status] || selectedRun.status}</Tag>
        </div>
        <dl className="factor-quality-grid">
          <dt className="factor-quality-label">运行 ID</dt>
          <dd className="factor-quality-value"><Text code copyable={{ text: selectedRun.runId, tooltips: ['复制运行 ID', '已复制'] }}>{selectedRun.runId}</Text></dd>
          {runParams && <>
            <dt className="factor-quality-label">评价参数</dt>
            <dd className="factor-quality-value"><Text type="secondary">{runParams}</Text></dd>
          </>}
        </dl>
        {ACTIVE.has(selectedRun.status) && <Progress percent={Number(selectedRun.progress || 0)} status="active" />}
        {selectedRun.status === 'failed' && <Alert type="error" showIcon message="评价未完成" description={selectedRun.errorCode || '请检查数据覆盖和运行记录。'} />}
        {result && selectedRun.analysisType !== 'portfolio_backtest' && <ResultPanel result={result} chartOption={chartOption} />}
      </> : <div className="factor-results-empty">
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={<div className="factor-empty-copy">
          <p>选择因子并提交一次评价</p>
          <p className="factor-empty-hint">将得到 IC / RankIC / 分位组收益与月度、年度稳定性</p>
        </div>} />
      </div>}
    </section>
  </div>;

  const portfolioPanel = <div className="factor-evaluation-layout factor-portfolio-layout">
    <form className="factor-config" onSubmit={submitPortfolioBacktest}>
      <Title level={5}>回测配置</Title>
      <label>因子<TreeSelect aria-label="组合因子" value={selectedFactorId} onChange={setSelectedFactorId} treeData={factorTree} treeDefaultExpandAll showSearch treeNodeFilterProp="title" placeholder="选择因子" /></label>
      <label>数据集 / 版本<Select aria-label="组合数据集" value={selectedDatasetKey} onChange={(value) => {
        setSelectedDatasetKey(value);
        const dataset = datasets.find((item) => `${item.id}:${item.version}` === value);
        if (dataset) {
          setEvaluation((current) => ({ ...current, ...defaultRange(dataset), adjustmentMode: dataset.adjustmentMode }));
          setPortfolio((current) => ({ ...current, ...defaultRange(dataset) }));
        }
      }} options={datasets.map((dataset) => ({ value: `${dataset.id}:${dataset.version}`, label: `${dataset.displayName || dataset.id} · ${dataset.version} · ${dataset.adjustmentMode}` }))} /></label>
      <div className="factor-date-grid">
        <label>开始日期<input aria-label="组合开始日期" type="date" min={selectedDataset?.coverageStart} max={selectedDataset?.coverageEnd} value={portfolio.startDate} onChange={(event) => setPortfolio((current) => ({ ...current, startDate: event.target.value }))} /></label>
        <label>结束日期<input aria-label="组合结束日期" type="date" min={selectedDataset?.coverageStart} max={selectedDataset?.coverageEnd} value={portfolio.endDate} onChange={(event) => setPortfolio((current) => ({ ...current, endDate: event.target.value }))} /></label>
      </div>
      <div className="factor-date-grid">
        <label>调仓频率<Select aria-label="调仓频率" value={portfolio.rebalanceFrequency} onChange={(rebalanceFrequency) => setPortfolio((current) => ({ ...current, rebalanceFrequency }))} options={[{ value: 'daily', label: '每日' }, { value: 'weekly', label: '每周' }, { value: 'monthly', label: '每月' }]} /></label>
        <label>持股数量<InputNumber aria-label="持股数量" min={1} max={200} precision={0} value={portfolio.holdingCount} onChange={(holdingCount) => setPortfolio((current) => ({ ...current, holdingCount }))} /></label>
      </div>
      <div className="factor-portfolio-benchmark"><Text strong>基准指数</Text><Text>沪深 300</Text><Text type="secondary">组合与基准均按开盘到开盘收益计算</Text></div>
      <Tooltip title="候选股票由回测程序根据数据集和回测区间自动确定；结果不代表扣费后的可执行收益。">
        <Alert type="warning" showIcon message="回测结果为毛收益：未模拟手续费、滑点、停牌、ST、涨跌停等交易限制" />
      </Tooltip>
      <Button type="primary" htmlType="submit" icon={<PlayCircleOutlined />} loading={submitting} disabled={!factors.length || !datasets.length}>运行组合回测</Button>
    </form>
    <section className="factor-results" aria-label="因子组合回测结果">
      {selectedRun?.analysisType === 'portfolio_backtest' ? <>
        <div className="factor-report-section-heading"><Title level={5}>当前组合回测</Title><Space><Tag color={STATUS_COLORS[selectedRun.status]}>{STATUS_LABELS[selectedRun.status] || selectedRun.status}</Tag>{matchesPortfolioSnapshot(selectedRun) && <Button icon={<CodeOutlined />} onClick={openStrategyDraft}>生成策略草稿</Button>}</Space></div>
        <dl className="factor-quality-grid">
          <dt className="factor-quality-label">运行 ID</dt>
          <dd className="factor-quality-value"><Text code copyable={{ text: selectedRun.runId }}>{selectedRun.runId}</Text></dd>
          {runParams && <><dt className="factor-quality-label">回测参数</dt><dd className="factor-quality-value"><Text type="secondary">{runParams}</Text></dd></>}
        </dl>
        {ACTIVE.has(selectedRun.status) && <Progress percent={Number(selectedRun.progress || 0)} status="active" />}
        {selectedRun.status === 'failed' && <Alert type="error" showIcon message="组合回测未完成" description={selectedRun.errorCode || '请检查数据覆盖和运行记录。'} />}
        {result && <PortfolioResultPanel result={result} />}
      </> : <div className="factor-results-empty">
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={<div className="factor-empty-copy">
          <p>配置因子组合并运行回测</p>
          <p className="factor-empty-hint">结果将展示组合与沪深 300 的净值、回撤、换手与持仓明细</p>
        </div>} />
      </div>}
    </section>
  </div>;

  const libraryPanel = <div className="factor-library-layout">
    <section aria-label="因子库">
      <div className="factor-library-toolbar" aria-label="因子库筛选">
        <Input allowClear aria-label="搜索因子" placeholder="搜索名称、说明或标识" value={librarySearch} onChange={(event) => setLibrarySearch(event.target.value)} />
        <Select aria-label="因子分类" value={libraryCategory} onChange={setLibraryCategory} options={CATEGORY_OPTIONS} />
        <Select aria-label="因子来源" value={librarySource} onChange={setLibrarySource} options={SOURCE_OPTIONS} />
      </div>
      <Table rowKey={(factor) => factor.versionId} columns={factorColumns} dataSource={filteredFactors} loading={loadState.loading} pagination={{ pageSize: 8 }} locale={{ emptyText: '暂无匹配因子' }} />
    </section>
    <form className="factor-editor" onSubmit={saveFactor}>
      <Title level={5}>新建因子</Title>
      <label>名称<Input aria-label="因子名称" value={factorName} maxLength={160} onChange={(event) => setFactorName(event.target.value)} required /></label>
      <label>公式<Input.TextArea aria-label="因子公式" value={factorSource} onChange={(event) => setFactorSource(event.target.value)} rows={3} placeholder="close / lag(close, 20) - 1" required /></label>
      <label>因子方向<Select aria-label="因子方向" value={factorDirection} onChange={setFactorDirection} options={[{ value: 'descending', label: '高值优先' }, { value: 'ascending', label: '低值优先' }]} /></label>
      <label>因子分类<Select aria-label="新建因子分类" value={factorCategory} onChange={setFactorCategory} options={CATEGORY_OPTIONS.filter((option) => option.value !== 'all')} /></label>
      <label>说明<Input.TextArea aria-label="因子说明" value={factorDescription} onChange={(event) => setFactorDescription(event.target.value)} rows={2} maxLength={2000} /></label>
      {factorError && <Alert type="error" showIcon message="因子未保存" description={errorText(factorError)} />}
      <Button type="primary" htmlType="submit" icon={<PlusOutlined />}>添加到因子库</Button>
      <Text type="secondary">仅允许行情字段和受限算子；财务字段、Python 与 SQL 不可用于历史评价。</Text>
    </form>
  </div>;

  const runsPanel = <>
    <Table rowKey="runId" columns={runColumns} dataSource={runs} loading={loadState.loading} pagination={{ pageSize: 10 }} locale={{ emptyText: '尚无因子评价记录' }} />
    {selectedRun && <div className="factor-run-detail"><Text strong>{selectedRun.runId}</Text><Text>状态：{STATUS_LABELS[selectedRun.status] || selectedRun.status}</Text><Text>阶段：{selectedRun.stage || '--'}</Text></div>}
  </>;

  return <main className="factor-research-page">
    <header className="factor-page-header">
      <div><Title level={2}>因子研究</Title><Text type="secondary">行情因子与横截面预测能力评价</Text></div>
      <Button aria-label="刷新因子研究" icon={<ReloadOutlined />} onClick={load} loading={loadState.loading}>刷新</Button>
    </header>
    {loadState.error && <Alert type="error" showIcon message="因子研究数据加载失败" description={errorText(loadState.error)} action={<Button onClick={load}>重试</Button>} />}
    {actionError && <Alert className="factor-action-error" type="error" showIcon message="操作未完成" description={errorText(actionError)} closable onClose={() => setActionError(null)} />}
    {!datasets.length && !loadState.loading && !loadState.error && <Alert type="warning" showIcon message="当前账号没有可用于因子评价的数据集" description="请确认已有 ready 状态的日频 ClickHouse 数据集及访问授权。" />}
    <Tabs
      activeKey={activeTab}
      onChange={setActiveTab}
      items={[
        { key: 'library', label: '因子库', children: libraryPanel },
        { key: 'evaluation', label: '因子评价', children: evaluationPanel },
        { key: 'runs', label: '运行记录', children: runsPanel },
        { key: 'portfolio', label: '因子组合回测', children: portfolioPanel }
      ]}
    />
    <Modal title="取消因子评价" open={Boolean(cancelTarget)} onCancel={() => setCancelTarget(null)} onOk={cancelRun} okText="确认取消" cancelText="继续运行" okButtonProps={{ danger: true }}>
      取消请求会发送到执行服务；运行记录保留，任务停止后状态再更新。
    </Modal>
    <Modal
      title="生成策略草稿"
      open={strategyModalOpen}
      onCancel={() => setStrategyModalOpen(false)}
      onOk={saveStrategyDraft}
      okText={savedStrategy ? '已保存' : '保存为策略草稿'}
      cancelText={savedStrategy ? '关闭' : '取消'}
      okButtonProps={{ loading: savingStrategy, disabled: Boolean(savedStrategy) }}
      width={820}
    >
      <Space direction="vertical" size="middle" style={{ width: '100%' }}>
        <Alert type="warning" showIcon message="回测报告为毛收益" description="生成策略会保留本次因子回测的股票池和选股规则，但普通策略回测仍受交易成本、风控和成交限制影响，实际结果不保证与因子报告一致。" />
        <Alert type="info" showIcon message="股票池与因子组合回测快照保持一致" description="指数股票池沿用本次回测使用的成分快照，不重建历史成分。保存仅创建草稿，不会发布、启动或下达实盘订单；策略在符合调仓条件的下一交易日开盘执行。" />
        <label>策略名称<Input aria-label="策略名称" maxLength={128} value={strategyName} onChange={(event) => setStrategyName(event.target.value)} /></label>
        <label>策略代码<Input.TextArea aria-label="策略代码预览" value={strategyCode} readOnly rows={18} className="factor-strategy-code-preview" /></label>
        {strategySaveError && <Alert type="error" showIcon message="策略未保存" description={errorText(strategySaveError)} />}
        {savedStrategy && <Space>
          <Alert type="success" showIcon message="已保存为策略草稿" description={savedStrategy.name || strategyName} />
          <Button onClick={() => navigate('/my-strategies')}>前往我的策略</Button>
        </Space>}
      </Space>
    </Modal>
  </main>;
}

// 指标说明：面向使用者，用大白话讲清每个指标看什么、多少算好。
const METRIC_HELP = {
  ic: '信息系数（IC）：衡量「因子值」与「之后一段时间的涨跌幅」之间的相关性。每个交易日算一次，再对整个区间取平均。取值在 -1 到 1 之间——越接近 1，说明因子越能挑出接下来会涨的股票；接近 0，说明几乎没有预测能力；为负，说明方向相反。经验上绝对值达到 0.03 以上才值得关注。',
  rankIc: '排序信息系数（RankIC）：和 IC 类似，但先把股票按因子值排名、再算相关性，而不是直接用数值。这样不易被少数极端值带偏，更能反映因子「给股票排序」的能力。数值含义与 IC 相同（-1 到 1，越大越好）。',
  icir: '信息系数信息比（ICIR）：等于 IC 均值 ÷ IC 的波动（标准差）。它衡量预测能力是否「稳定」——数值越大，说明因子长期持续有效，而不是靠某几天偶然命中。接近 0 表示时好时坏、不太可靠；经验上 0.3 以上较稳，1 以上很强。',
  topBottomSpread: '头尾组收益差：把股票按因子值从低到高分成若干组，取「因子值最高的一组」与「最低的一组」的平均未来收益之差。它剔除了大盘涨跌的影响，只反映因子的选股能力——理想情况下应明显为正、越大越好；接近 0 或为负，说明因子分不出好坏。',
};

// 指标卡：标题右上角带一个「?」，鼠标悬停浮动显示该指标说明。
function MetricStatistic({ title, value, precision, help }) {
  return <Statistic
    title={<span className="factor-metric-title">
      <span>{title}</span>
      {help && <Tooltip title={help} placement="topRight" classNames={{ root: 'factor-metric-tooltip' }}>
        <QuestionCircleOutlined className="factor-metric-help" role="img" aria-label={`${title} 说明`} tabIndex={0} />
      </Tooltip>}
    </span>}
    value={value}
    precision={precision}
  />;
}

// 稳定性分析：按月 / 按年拆分各期指标，观察预测力是否长期稳定
function StabilityTable({ rows }) {
  const data = Array.isArray(rows) ? rows : [];
  return <Table
    size="small"
    rowKey="period"
    pagination={false}
    locale={{ emptyText: '暂无稳定性数据' }}
    dataSource={data}
    columns={[
      { title: '区间', dataIndex: 'period' },
      { title: 'IC 均值', render: (_, row) => percent(row.ic?.mean) },
      { title: 'RankIC 均值', render: (_, row) => percent(row.rankIc?.mean) },
      { title: 'ICIR', render: (_, row) => (Number.isFinite(Number(row.ic?.icir)) ? Number(row.ic.icir).toFixed(2) : '--') },
      { title: '头尾组收益差', render: (_, row) => percent(row.topBottomSpread?.mean) },
      { title: '有效日', dataIndex: 'validDates' }
    ]}
  />;
}

function ResultPanel({ result, chartOption }) {
  const warnings = Array.isArray(result.warnings) ? result.warnings : [];
  const coverage = result.coverage || {};
  const stability = result.stability;
  const hasStability = Boolean(stability?.month?.length || stability?.year?.length);
  // 分位组柱状图：柱顶标数值、按正负着色，并画一条市场基准参考线
  const marketMean = result.summary?.meanForwardReturn;
  const quantileEntries = Object.entries(result.summary?.quantileReturns || {})
    .map(([group, value]) => ({ label: `第 ${group} 组`, value: Number(value) }))
    .sort((a, b) => Number(a.label.replace(/\D/g, '')) - Number(b.label.replace(/\D/g, '')));
  const quantileBar = {
    type: 'bar',
    barMaxWidth: 46,
    data: quantileEntries.map((entry) => ({ value: entry.value, itemStyle: { color: entry.value >= 0 ? '#176B58' : '#C0504D' } })),
    label: { show: true, position: 'top', formatter: (params) => percent(params.value), color: '#43515e', fontSize: 11 }
  };
  if (marketMean !== null && marketMean !== undefined) {
    quantileBar.markLine = {
      silent: true, symbol: 'none',
      lineStyle: { color: '#8c9aa5', type: 'dashed' },
      label: { formatter: '基准', color: '#8c9aa5', position: 'insideEndTop' },
      data: [{ yAxis: marketMean }]
    };
  }
  const quantileOption = {
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, valueFormatter: (value) => percent(value) },
    grid: { left: 56, right: 24, top: 28, bottom: 30 },
    xAxis: { type: 'category', data: quantileEntries.map((entry) => entry.label), axisLabel: { color: '#43515e' } },
    yAxis: { type: 'value', axisLabel: { formatter: (value) => percent(value) }, splitLine: { lineStyle: { color: '#eef2f4' } } },
    series: [quantileBar]
  };
  return <div className="factor-result-report">
    <section className="factor-report-quality" aria-label="覆盖率与数据警告">
      <div className="factor-report-section-heading"><Title level={5}>数据覆盖与质量</Title><Text type="secondary">查询时间：{formatTimestamp(result.dataset?.queryAt)}</Text></div>
      <dl className="factor-quality-grid">
        {result.universe?.definition?.type === 'index' && <>
          <dt className="factor-quality-label">指数成分口径</dt>
          <dd className="factor-quality-value"><Text>当前成分固定用于评价区间</Text><Text type="secondary">{result.universe?.symbols ?? 0} 只</Text></dd>
        </>}
        <dt className="factor-quality-label">平均覆盖率</dt>
        <dd className="factor-quality-value">
          <Progress percent={Math.round(Number(coverage.mean || 0) * 100)} showInfo={false} size="small" />
          <strong>{Math.round(Number(coverage.mean || 0) * 100)}%</strong>
          <Text type="secondary">{coverage.dates ?? 0} 个评价日 / {coverage.universeSymbols ?? 0} 只可观测代码</Text>
        </dd>
        <dt className="factor-quality-label">收益样本</dt>
        <dd className="factor-quality-value"><Text type="secondary">{sampleDefinitionText(result)}</Text></dd>
      </dl>
      {warnings.length ? (
        <Collapse
          size="small"
          className="factor-warnings"
          expandIconPosition="end"
          items={[{
            key: 'warnings',
            label: <span className="factor-warnings-label"><WarningOutlined /> 数据质量提示（<span className="factor-warning-count">{warnings.length}</span> 条）</span>,
            children: <ul className="factor-warning-list">
              {warnings.map((warning, index) => <li key={`${warning.code || 'warning'}-${index}`}>
                <strong>{WARNING_TITLES[warning.code] || warning.code || '数据提示'}</strong>
                <span>{warning.message || String(warning)}</span>
              </li>)}
            </ul>
          }]}
        />
      ) : <div className="factor-quality-ok"><CheckCircleOutlined /><Text>未发现数据质量提示</Text></div>}
    </section>
    <section aria-label="因子统计指标">
      <Title level={5}>横截面预测能力</Title>
      <Text type="secondary">评价方向：{result.factor?.direction === 'ascending' ? '低值优先' : '高值优先'}（IC 与分组已按此方向对齐）</Text>
      <div className="factor-metric-grid">
        <MetricStatistic title="IC 均值" value={percent(metric(result, 'ic'))} help={METRIC_HELP.ic} />
        <MetricStatistic title="RankIC 均值" value={percent(metric(result, 'rankIc'))} help={METRIC_HELP.rankIc} />
        <MetricStatistic title="ICIR" value={metric(result, 'ic', 'icir') ?? '--'} precision={2} help={METRIC_HELP.icir} />
        <MetricStatistic title="头尾组收益差" value={percent(result.summary?.topBottomSpread?.mean)} help={METRIC_HELP.topBottomSpread} />
      </div>
      {Array.isArray(result.series) && result.series.length > 0 && <ReactECharts data-testid="factor-ic-chart" option={chartOption} style={{ height: 300 }} />}
      <div className="factor-quantile-baseline">
        <Text type="secondary">全市场平均前瞻收益（基准）：<strong>{percent(result.summary?.meanForwardReturn)}</strong></Text>
        <Tooltip title="评价区间内所有股票的平均未来收益，作为对照基准。分位组收益与它的差距才反映因子的选股能力——若各组都贴近它，说明因子分不出好坏。" placement="top" classNames={{ root: 'factor-metric-tooltip' }}>
          <QuestionCircleOutlined className="factor-metric-help" role="img" aria-label="市场基准说明" tabIndex={0} />
        </Tooltip>
      </div>
      {quantileEntries.length > 0 && <ReactECharts className="factor-quantile-chart" data-testid="factor-quantile-chart" option={quantileOption} style={{ height: 280 }} />}
    </section>
    {hasStability && <section aria-label="稳定性分析">
      <Title level={5}>稳定性分析</Title>
      <Text type="secondary">按月 / 按年拆分各期指标，观察因子预测力是否长期稳定。</Text>
      <Tabs
        size="small"
        items={[
          { key: 'month', label: '按月', children: <StabilityTable rows={stability?.month} /> },
          { key: 'year', label: '按年', children: <StabilityTable rows={stability?.year} /> }
        ]}
      />
    </section>}
  </div>;
}

function PortfolioResultPanel({ result }) {
  const summary = result?.summary || {};
  const series = Array.isArray(result?.series) ? result.series : [];
  const holdings = Array.isArray(result?.holdings) ? result.holdings : [];
  const trades = Array.isArray(result?.trades) ? result.trades : [];
  const warnings = Array.isArray(result?.warnings) ? result.warnings : [];
  const netValueOption = {
    color: ['#176B58', '#D48A24'],
    tooltip: { trigger: 'axis', valueFormatter: (value) => Number.isFinite(Number(value)) ? Number(value).toFixed(4) : '--' },
    legend: { data: ['组合净值', '沪深 300 基准'] },
    grid: { left: 54, right: 20, top: 38, bottom: 34 },
    xAxis: { type: 'category', data: series.map((row) => row.valuationDate), boundaryGap: false },
    yAxis: { type: 'value', scale: true },
    series: [
      { name: '组合净值', type: 'line', showSymbol: false, data: series.map((row) => row.normalizedValue) },
      { name: '沪深 300 基准', type: 'line', showSymbol: false, data: series.map((row) => row.benchmarkNormalizedValue) }
    ]
  };
  const drawdownOption = {
    color: ['#C0504D'],
    tooltip: { trigger: 'axis', valueFormatter: (value) => percent(value) },
    grid: { left: 54, right: 20, top: 18, bottom: 30 },
    xAxis: { type: 'category', data: series.map((row) => row.valuationDate), boundaryGap: false },
    yAxis: { type: 'value', axisLabel: { formatter: (value) => `${(Number(value) * 100).toFixed(0)}%` } },
    series: [{ name: '回撤', type: 'line', areaStyle: { opacity: 0.12 }, showSymbol: false, data: series.map((row) => row.drawdown) }]
  };
  const weightText = (value) => percent(value);
  const dateText = (row) => `${row.signalDate || '--'} / ${row.entryDate || '--'}`;

  return <div className="factor-result-report factor-portfolio-report">
    <section aria-label="组合收益指标">
      <div className="factor-report-section-heading"><Title level={5}>组合绩效</Title><Tag color="gold">毛收益 · 未扣交易成本</Tag></div>
      <div className="factor-metric-grid factor-portfolio-metric-grid">
        <MetricStatistic title="组合总收益" value={percent(summary.totalReturn)} />
        <MetricStatistic title="沪深 300 基准" value={percent(summary.benchmarkReturn)} />
        <MetricStatistic title="超额收益" value={percent(summary.excessReturn)} />
        <MetricStatistic title="年化收益" value={percent(summary.annualizedReturn)} />
        <MetricStatistic title="年化波动" value={percent(summary.annualizedVolatility)} />
        <MetricStatistic title="Sharpe" value={summary.sharpeRatio == null ? '--' : Number(summary.sharpeRatio).toFixed(2)} />
        <MetricStatistic title="最大回撤" value={percent(summary.maxDrawdown)} />
        <MetricStatistic title="平均换手率" value={percent(summary.averageTurnover)} />
      </div>
      <div className="factor-portfolio-counts">
        <Text>调仓 {summary.rebalanceCount ?? '--'} 次</Text>
        <Text>交易记录 {summary.tradeCount ?? trades.length} 条</Text>
        <Text>最大持股 {summary.holdingCount ?? '--'} 只</Text>
        <Text>收益口径：次日开盘买入，开盘到开盘</Text>
      </div>
      {series.length > 0 ? <>
        <Title level={5}>组合净值</Title>
        <ReactECharts data-testid="factor-portfolio-chart" option={netValueOption} style={{ height: 300 }} />
        <Title level={5}>回撤曲线</Title>
        <ReactECharts data-testid="factor-portfolio-drawdown-chart" option={drawdownOption} style={{ height: 190 }} />
      </> : <Empty description="没有可展示的净值序列" />}
    </section>
    {warnings.length > 0 && <section className="factor-portfolio-warnings" aria-label="回测限制与数据提示">
      {warnings.map((warning, index) => <Alert key={`${warning.code || 'warning'}-${index}`} type={warning.code === 'A_SHARE_CONSTRAINTS_INCOMPLETE' ? 'warning' : 'info'} showIcon message={WARNING_TITLES[warning.code] || warning.code || '回测提示'} description={warning.message || String(warning)} />)}
    </section>}
    <section aria-label="组合持仓明细">
      <Title level={5}>持仓明细</Title>
      <Table size="small" rowKey={(row, index) => `${row.entryDate}-${row.code}-${index}`} dataSource={holdings} pagination={{ pageSize: 8, size: 'small' }} scroll={{ x: 600 }} locale={{ emptyText: '暂无持仓明细' }} columns={[
        { title: '信号日 / 买入日', render: (_, row) => dateText(row) },
        { title: '股票代码', dataIndex: 'code' },
        { title: '因子值', dataIndex: 'factorValue', render: (value) => Number.isFinite(Number(value)) ? Number(value).toFixed(4) : '--' },
        { title: '目标权重', dataIndex: 'weight', render: weightText }
      ]} />
    </section>
    <section aria-label="组合交易明细">
      <Title level={5}>调仓明细</Title>
      <Table size="small" rowKey={(row, index) => `${row.entryDate}-${row.code}-${row.side}-${index}`} dataSource={trades} pagination={{ pageSize: 8, size: 'small' }} scroll={{ x: 700 }} locale={{ emptyText: '暂无调仓明细' }} columns={[
        { title: '信号日 / 执行日', render: (_, row) => dateText(row) },
        { title: '股票代码', dataIndex: 'code' },
        { title: '方向', dataIndex: 'side', render: (value) => value === 'BUY' ? '买入' : value === 'SELL' ? '卖出' : value || '--' },
        { title: '调仓前', dataIndex: 'weightBefore', render: weightText },
        { title: '调仓后', dataIndex: 'weightAfter', render: weightText },
        { title: '权重变化', dataIndex: 'weightChange', render: weightText }
      ]} />
    </section>
  </div>;
}
