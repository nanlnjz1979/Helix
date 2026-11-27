import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, DatePicker, Form, Input, InputNumber, Select, Space, Switch, message } from 'antd';
import { ArrowLeftOutlined, CalculatorOutlined, PlayCircleOutlined, ReloadOutlined, UnorderedListOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { useLocation, useNavigate, useParams } from 'react-router-dom';
import {
  typedBacktestClient,
  typedDatasetClient,
  typedStrategyClient
} from '../services/typedHelixApi';
import { collectStrategyParameters, initialStrategyParamValues, parseStrategyParams } from '../utils/strategyParams';
import { DEFAULT_ENTRY_POINT, ENTRY_POINTS, normalizeEntryPoint } from '../utils/strategyEntryPoint';
import './backtestCreate.css';

const DEFAULT_START = dayjs().subtract(365, 'day').startOf('day');
const DEFAULT_END = dayjs().startOf('day');
const ADJUSTMENT_LABELS = { none: '不复权', qfq: '前复权', hfq: '后复权' };
const ETF_PREFIXES = new Set([
  '159', '501', '510', '511', '512', '513', '515', '516', '518',
  '560', '561', '562', '563', '588'
]);
const SHARE_PREFIXES = new Set([
  '000', '001', '002', '003', '200', '300', '301', '430', '600', '601',
  '603', '605', '688', '689', '900', '920'
]);

function adjustmentLabel(mode) {
  if (!mode) return '--';
  return ADJUSTMENT_LABELS[mode] || mode;
}

function canonicalAdjustmentMode(mode) {
  const value = String(mode || '').trim().toLowerCase();
  if (value === 'hfq' || value === '后复权') return 'hfq';
  if (value === 'qfq' || value === '前复权') return 'qfq';
  if (value === 'none' || value === '不复权') return 'none';
  return value;
}

export function supportedAdjustmentModes(dataset) {
  const declared = Array.isArray(dataset?.adjustmentModes)
    ? dataset.adjustmentModes
    : [dataset?.adjustmentMode];
  return [...new Set(declared.map(canonicalAdjustmentMode).filter(Boolean))];
}

export function inferStrategyMarket(code) {
  const assignment = String(code || '').match(
    /^\s*STOCK_POOL(?:\s*:[^=\n]+)?\s*=\s*\[(.*?)]/ms
  );
  if (!assignment) return null;
  const markets = new Set();
  for (const match of assignment[1].matchAll(/(?<!\d)(\d{6})(?!\d)/g)) {
    const prefix = match[1].slice(0, 3);
    if (ETF_PREFIXES.has(prefix)) markets.add('CN_A_ETF');
    if (SHARE_PREFIXES.has(prefix)) markets.add('CN_A_SHARE');
  }
  return markets.size === 1 ? [...markets][0] : null;
}

function canonicalMarket(market) {
  const value = String(market || '').trim().toUpperCase();
  return value === 'CN_A_SHARE' || value === 'CN_A_ETF' ? value : null;
}

export function datasetMarkets(market) {
  return [...new Set(String(market || '').toUpperCase().match(/CN_A_SHARE|CN_A_ETF/g) || [])];
}

export function preferredDataset(datasets, strategyMarket) {
  if (!Array.isArray(datasets) || datasets.length === 0) return undefined;
  const market = canonicalMarket(strategyMarket);
  if (market) {
    const exact = datasets.find((dataset) => datasetMarkets(dataset.market).length === 1
      && datasetMarkets(dataset.market)[0] === market);
    if (exact) return exact;
    const supporting = datasets.find((dataset) => datasetMarkets(dataset.market).includes(market));
    if (supporting) return supporting;
  }

  // 动态选股策略通常没有静态 STOCK_POOL。组合包会让后端按实际股票池展开主行情，
  // 因此未知市场优先组合能力，其次 A 股，避免默认落到 ETF 后在准入阶段失败。
  const combined = datasets.find((dataset) => {
    const markets = datasetMarkets(dataset.market);
    return markets.includes('CN_A_SHARE') && markets.includes('CN_A_ETF');
  });
  if (combined) return combined;
  const share = datasets.find((dataset) => datasetMarkets(dataset.market).includes('CN_A_SHARE'));
  return share || datasets[0];
}

function datasetChoiceLabel(dataset) {
  const name = typeof dataset.displayName === 'string' && dataset.displayName.trim()
    ? dataset.displayName.trim()
    : dataset.id;
  const adjustment = adjustmentLabel(dataset.adjustmentMode);
  return adjustment && adjustment !== '--' ? `${name} · ${adjustment}` : name;
}

function datasetVersionChoiceLabel(dataset) {
  const coverage = dataset.coverageStart && dataset.coverageEnd
    ? `${dataset.coverageStart} 至 ${dataset.coverageEnd}`
    : '';
  return [`版本 ${dataset.version}`, coverage].filter(Boolean).join(' · ');
}

export function buildBacktestRequest(values, dataset) {
  let parameters = values.parameters || {};
  if (typeof parameters === 'string') {
    try {
      parameters = JSON.parse(parameters || '{}');
    } catch {
      // 直接抛 JSON.parse 的原始报错对用户没有意义，换成能照着改的提示。
      throw new Error('策略参数不是合法 JSON，请检查大括号、引号与逗号');
    }
  }
  if (!parameters || Array.isArray(parameters) || typeof parameters !== 'object') {
    throw new Error('策略参数必须是 JSON 对象');
  }
  const [start, end] = values.dateRange;
  const entryPoint = values.strategyEntryPoint || DEFAULT_ENTRY_POINT;
  const supportedModes = supportedAdjustmentModes(dataset);
  const defaultMode = canonicalAdjustmentMode(dataset.adjustmentMode);
  const adjustmentMode = supportedModes.includes(defaultMode) ? defaultMode : supportedModes[0];
  if (entryPoint === 'qwesdk_callback_v1' && !supportedModes.includes('hfq')) {
    throw new Error('回调式回测固定使用后复权(HFQ)数据，请选择支持 HFQ 的数据集');
  }
  return {
    strategyVersionId: values.strategyVersionId,
    parameters,
    dataset: {
      id: dataset.id,
      version: dataset.version,
      manifestHash: dataset.manifestHash,
      adjustmentMode: entryPoint === 'qwesdk_callback_v1' ? 'hfq' : adjustmentMode
    },
    dateRange: { start: start.format('YYYY-MM-DD'), end: end.format('YYYY-MM-DD') },
    initialCapital: String(values.initialCapital),
    benchmark: values.benchmark,
    costModelVersionId: values.costModelVersionId || null,
    riskRuleSetVersionId: values.riskRuleSetVersionId || null,
    strategyEntryPoint: entryPoint
  };
}

export function normalizeDateRangeForDataset(dateRange, dataset) {
  if (!Array.isArray(dateRange) || dateRange.length !== 2
      || !dataset?.coverageStart || !dataset?.coverageEnd) {
    return dateRange;
  }
  const coverageStart = dayjs(dataset.coverageStart).startOf('day');
  const coverageEnd = dayjs(dataset.coverageEnd).endOf('day');
  if (!coverageStart.isValid() || !coverageEnd.isValid()) return dateRange;

  const currentStart = dayjs(dateRange[0]);
  const currentEnd = dayjs(dateRange[1]);
  if (!currentStart.isValid() || !currentEnd.isValid()) {
    return [coverageStart, coverageEnd];
  }

  const normalizedStart = currentStart.isBefore(coverageStart) ? coverageStart : currentStart;
  const normalizedEnd = currentEnd.isAfter(coverageEnd) ? coverageEnd : currentEnd;
  return normalizedStart.isAfter(normalizedEnd)
    ? [coverageStart, coverageEnd]
    : [normalizedStart, normalizedEnd];
}

export function getBacktestActionError(error, fallback) {
  const data = error?.response?.data || {};
  return {
    message: data.message || data.code || error?.message || fallback,
    code: data.code || ''
  };
}

function renderActionError(detail) {
  return (
    <Space direction="vertical">
      <span>{detail.message}</span>
      {detail.code && <code>{detail.code}</code>}
    </Space>
  );
}

export default function BacktestCreate() {
  const navigate = useNavigate();
  const location = useLocation();
  const { strategyId: routeStrategyId } = useParams();
  const [form] = Form.useForm();
  const strategyEntryPoint = Form.useWatch('strategyEntryPoint', form) || DEFAULT_ENTRY_POINT;
  // 两种模式最要紧的差别是「拿不拿得到区间前的行情」和「脚本能否自己组织执行流程」，
  // 光说回调/脚本用户看不出来，之前就是因为这句只写"适合常规策略"，把需要指标的策略带进了回调式的坑。
  const strategyEntryHelp = {
    qwesdk_script: '由 main(runtime) 启动，策略可先加载含预热期的完整行情再自行组织执行流程；需要均线、动量等历史指标的策略用这个。成交口径由代码决定——调用了成对读取面板即为「复权信号 + 真实成交」。',
    qwesdk_callback_v1: '回测框架先调用 initialize，再按交易日调用 handle_data 处理行情。固定使用后复权(HFQ)信号和不复权(raw)成交；区间前的行情只用于算指标列，不参与交易；需要自行组织执行流程的策略请用脚本式。'
  }[strategyEntryPoint] || '';
  const [strategies, setStrategies] = useState([]);
  const [datasets, setDatasets] = useState([]);
  const [versionsByStrategy, setVersionsByStrategy] = useState({});
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [submittedRun, setSubmittedRun] = useState(null);
  const [loadError, setLoadError] = useState('');
  const [datasetAccessError, setDatasetAccessError] = useState('');
  const [datasetLoadError, setDatasetLoadError] = useState('');
  const [quote, setQuote] = useState(null);
  const [pointsError, setPointsError] = useState('');
  const [quoteError, setQuoteError] = useState(null);
  const [submitError, setSubmitError] = useState(null);
  const [selectedStrategyId, setSelectedStrategyId] = useState(null);
  const [strategyMarket, setStrategyMarket] = useState(null);
  const [selectedDatasetId, setSelectedDatasetId] = useState(null);
  const [selectedDatasetVersion, setSelectedDatasetVersion] = useState(null);
  const [catalogRetryKey, setCatalogRetryKey] = useState(0);
  const strategyEntryPointRequest = useRef(0);
  // 记录「参数框已经为哪个策略回填过」，避免同一策略被重复解析时覆盖用户改过的内容。
  const strategyParametersPrefilledFor = useRef(null);
  // 入口契约同理，而且后果更隐蔽：目录重试会把同一个策略再解析一次，若每次都按策略声明覆盖，
  // 用户手选的「双口径脚本式」会被静默打回脚本式——而双口径回测恰恰要求 v2 入口，跑了才会报错。
  const strategyEntryPointPrefilledFor = useRef(null);
  // 自动选择只在用户尚未手动选过数据集时生效。策略详情异步返回后可以纠正初始的
  // 「最新数据集」选择；目录重试和策略参数刷新则不能覆盖用户手选。
  const datasetManualSelection = useRef(false);
  // 从选中策略的代码解析出的 StrategyParams 声明；saved 是策略保存的原始 parameters，
  // 用来保留不属于 StrategyParams 的键（如 factorBacktest 元数据）。
  const [strategyParams, setStrategyParams] = useState([]);
  const [savedStrategyParameters, setSavedStrategyParameters] = useState({});
  // 入口契约是策略源码的属性（源码必须提供对应的入口函数），不是回测参数，
  // 所以这里不再让用户选，只把「按哪套跑」和「策略有没有声明」摊开给人看。
  const entryPointLabel = ENTRY_POINTS.find((option) => option.value === strategyEntryPoint)?.label || strategyEntryPoint;
  // 三种情况要分开说：还没选策略、策略声明了入口、老策略没声明入口。
  // 最后一种以前能靠下拉手动兜住，现在只能提示去策略编辑器补声明——不能装作没这回事。
  const entryPointNote = !selectedStrategyId
    ? '选择策略后按其入口契约自动确定'
    : (savedStrategyParameters && savedStrategyParameters.strategyEntryPoint
      ? '由策略的入口契约决定，要改请到策略编辑器'
      : '该策略未声明入口契约，按默认的回调式运行；需要脚本式请先在策略编辑器里声明');
  const visibleDatasets = useMemo(
    () => strategyEntryPoint === 'qwesdk_callback_v1'
      ? datasets.filter((dataset) => supportedAdjustmentModes(dataset).includes('hfq'))
      : datasets,
    [datasets, strategyEntryPoint]
  );

  const loadStrategyEntryPoint = useCallback(async (strategyId) => {
    const requestId = ++strategyEntryPointRequest.current;
    // 这里**不能**先无条件重置成默认值：策略一旦被重新解析（切策略、重新取目录）就会走这条路，
    // 用户手选的入口会被静默冲掉，而恢复依据只有策略保存时声明的那个值。只在确实读到
    // 策略声明之后才覆盖；读不到就保持当前选择不动。
    if (!strategyId) {
      form.setFieldValue('strategyEntryPoint', DEFAULT_ENTRY_POINT);
      setStrategyParams([]);
      setSavedStrategyParameters({});
      setStrategyMarket(null);
      strategyParametersPrefilledFor.current = null;
      strategyEntryPointPrefilledFor.current = null;
      datasetManualSelection.current = false;
      return;
    }
    try {
      const strategy = await typedStrategyClient.get(strategyId);
      if (requestId !== strategyEntryPointRequest.current || form.getFieldValue('strategyId') !== strategyId) return;
      // 只在该策略第一次解析时按声明回填入口；再次解析（目录重试、路由重载）保留用户当前选择。
      if (strategyEntryPointPrefilledFor.current !== strategyId) {
        strategyEntryPointPrefilledFor.current = strategyId;
        // 存量策略可能存的是历史脚本入口值，必须归一——否则下拉里会落一个已不存在的选项。
        form.setFieldValue('strategyEntryPoint', normalizeEntryPoint(strategy?.parameters?.strategyEntryPoint));
      }
      setStrategyMarket(inferStrategyMarket(strategy?.code));
      // 参数表单从代码里的 StrategyParams 解析：保存过的值优先，代码里的默认值兜底。
      const parsed = parseStrategyParams(strategy?.code);
      setStrategyParams(parsed);
      setSavedStrategyParameters(strategy?.parameters || {});
      // 只在该策略第一次解析时回填：重新取目录会把同一个策略再解析一次，那时用户可能已经改过表单。
      if (strategyParametersPrefilledFor.current !== strategyId) {
        strategyParametersPrefilledFor.current = strategyId;
        form.setFieldValue('strategyParams', initialStrategyParamValues(parsed, strategy?.parameters));
      }
    } catch {
      // 读不到策略声明时保持用户手选的入口不动，但参数列表必须清空——否则会显示上一个策略的参数。
      if (requestId === strategyEntryPointRequest.current) {
        setStrategyParams([]);
        setSavedStrategyParameters({});
        setStrategyMarket(null);
      }
    }
  }, [form]);

  const loadCatalogs = useCallback(async (isActive) => {
    setLoading(true);
    setLoadError('');
    setDatasetAccessError('');
    setDatasetLoadError('');
    try {
      const [strategyResult, datasetResult] = await Promise.allSettled([
        typedStrategyClient.list(),
        typedDatasetClient.listReady()
      ]);
      const strategyError = strategyResult.status === 'rejected' ? strategyResult.reason : null;
      const datasetError = datasetResult.status === 'rejected' ? datasetResult.reason : null;
      if (strategyError) {
        setLoadError(strategyError?.response?.data?.message
          || strategyError?.response?.data?.code
          || strategyError?.message
          || '策略目录加载失败');
      }
      if (datasetError) {
        const code = datasetError?.response?.data?.code;
        const datasetMessage = datasetError?.response?.data?.message
          || datasetError?.response?.data?.code
          || datasetError?.message
          || '数据集目录加载失败';
        setDatasetLoadError(datasetMessage);
        if (code === 'DATASET_ACCESS_DENIED') {
          setDatasetAccessError(datasetError?.response?.data?.message
            || datasetError?.message
            || '当前账号没有访问该数据集的授权');
        } else if (!strategyError) {
          setLoadError(datasetMessage);
        }
      }
      const nextStrategies = strategyResult.status === 'fulfilled' && Array.isArray(strategyResult.value?.items)
        ? strategyResult.value.items : [];
      const nextDatasets = datasetResult.status === 'fulfilled' && Array.isArray(datasetResult.value?.items)
        ? datasetResult.value.items : [];
      const versionEntries = strategyError ? [] : await Promise.all(nextStrategies.map(async (strategy) => {
        const versions = await typedStrategyClient.listVersions(strategy.id);
        return [strategy.id, Array.isArray(versions?.items)
          ? versions.items.filter((version) => version.status === 'draft' || version.status === 'published')
          : []];
      }));
      if (!isActive()) return;
      setStrategies(nextStrategies);
      setDatasets(nextDatasets);
      const nextVersionsByStrategy = Object.fromEntries(versionEntries);
      setVersionsByStrategy(nextVersionsByStrategy);
      const requestedStrategyId = routeStrategyId || location.state?.strategyId;
      if (requestedStrategyId && nextStrategies.some((strategy) => strategy.id === requestedStrategyId)) {
        setSelectedStrategyId(requestedStrategyId);
        const runnableVersions = nextVersionsByStrategy[requestedStrategyId] || [];
        form.setFieldsValue({
          strategyId: requestedStrategyId,
          // 默认选最新版本：后端按 version_no DESC 返回，[0] 即最新那个。
          ...(runnableVersions.length > 0 ? { strategyVersionId: runnableVersions[0].id } : {})
        });
        loadStrategyEntryPoint(requestedStrategyId);
      }
    } catch (error) {
      if (!isActive()) return;
      setLoadError(error?.response?.data?.message
        || error?.response?.data?.code
        || error?.message
        || '目录加载失败');
    } finally {
      if (isActive()) setLoading(false);
    }
  }, [form, loadStrategyEntryPoint, location.state?.strategyId, routeStrategyId]);

  useEffect(() => {
    let active = true;
    loadCatalogs(() => active);
    return () => { active = false; };
  }, [catalogRetryKey, loadCatalogs]);

  const runnableVersions = useMemo(
    () => Object.values(versionsByStrategy).flat(),
    [versionsByStrategy]
  );
  const selectedStrategyVersions = selectedStrategyId
    ? versionsByStrategy[selectedStrategyId] || []
    : [];
  const selectedDataset = useMemo(
    () => datasets.find((dataset) => dataset.id === selectedDatasetId
      && dataset.version === selectedDatasetVersion),
    [datasets, selectedDatasetId, selectedDatasetVersion]
  );

  useEffect(() => {
    if (visibleDatasets.length === 0 || datasetManualSelection.current) return;
    const dataset = preferredDataset(visibleDatasets, strategyMarket);
    if (selectedDatasetId === dataset.id && selectedDatasetVersion === dataset.version) return;
    setSelectedDatasetId(dataset.id);
    setSelectedDatasetVersion(dataset.version);
    form.setFieldsValue({ datasetId: dataset.id, datasetVersion: dataset.version });
    form.setFieldValue('dateRange', normalizeDateRangeForDataset(form.getFieldValue('dateRange'), dataset));
  }, [form, selectedDatasetId, selectedDatasetVersion, strategyMarket, visibleDatasets]);

  useEffect(() => {
    if (strategyEntryPoint !== 'qwesdk_callback_v1' || visibleDatasets.length === 0) return;
    const current = visibleDatasets.find((dataset) => dataset.id === selectedDatasetId
      && dataset.version === selectedDatasetVersion);
    if (current) return;
    const latest = visibleDatasets[0];
    setSelectedDatasetId(latest.id);
    setSelectedDatasetVersion(latest.version);
    form.setFieldsValue({ datasetId: latest.id, datasetVersion: latest.version });
    form.setFieldValue('dateRange', normalizeDateRangeForDataset(form.getFieldValue('dateRange'), latest));
  }, [form, selectedDatasetId, selectedDatasetVersion, strategyEntryPoint, visibleDatasets]);
  const canSubmit = selectedStrategyId
    ? selectedStrategyVersions.length > 0
    : runnableVersions.length > 0;

  // 参数控件绑在表单的 strategyParams 下；提交前与策略保存的其它参数合成最终的 parameters。
  const withStrategyParameters = useCallback((values) => ({
    ...values,
    parameters: collectStrategyParameters(strategyParams, values?.strategyParams, savedStrategyParameters)
  }), [savedStrategyParameters, strategyParams]);

  const handleQuote = async () => {
    let values;
    try {
      values = await form.validateFields();
    } catch (error) {
      setQuoteError(null);
      setPointsError('请先补全回测输入后获取报价');
      return;
    }
    let request;
    try {
      const dataset = visibleDatasets.find((item) => item.id === values.datasetId && item.version === values.datasetVersion);
      if (!dataset) throw new Error('请选择有效的数据集版本');
      request = buildBacktestRequest(withStrategyParameters(values), dataset);
    } catch (error) {
      setQuoteError(null);
      setPointsError('请先补全回测输入后获取报价');
      message.error(error?.message || '报价获取失败');
      return;
    }
    setQuote(null);
    setQuoteError(null);
    setPointsError('');
    setSubmitting(true);
    try {
      const response = await typedBacktestClient.quoteRun(request);
      setQuote(response);
    } catch (error) {
      const detail = getBacktestActionError(error, '报价获取失败');
      if (detail.code === 'POINTS_INSUFFICIENT') {
        setPointsError(detail.message);
      } else {
        setQuoteError(detail);
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleStrategyChange = (strategyId) => {
    setSelectedStrategyId(strategyId || null);
    setStrategyMarket(null);
    datasetManualSelection.current = false;
    form.setFieldValue('strategyVersionId', undefined);
    loadStrategyEntryPoint(strategyId);
    // 默认选最新版本：后端按 version_no DESC 返回，[0] 即最新那个。
    if (strategyId && versionsByStrategy[strategyId]?.length > 0) {
      form.setFieldValue('strategyVersionId', versionsByStrategy[strategyId][0].id);
    }
  };

  const handleSubmit = async (values) => {
    const dataset = visibleDatasets.find((item) => item.id === values.datasetId && item.version === values.datasetVersion);
    if (!dataset) {
      message.error('请选择有效的数据集版本');
      return;
    }
    let request;
    try {
      request = buildBacktestRequest(withStrategyParameters(values), dataset);
    } catch (error) {
      message.error(error.message || '策略参数不合法');
      return;
    }
    setSubmitError(null);
    setPointsError('');
    setQuote(null);
    setSubmitting(true);
    try {
      const serverQuote = await typedBacktestClient.quoteRun(request);
      setQuote(serverQuote);
      const response = await typedBacktestClient.createRun(
        request,
        `web-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
      );
      setQuote({ ...serverQuote, ...response });
      setSubmittedRun(response);
      if (!response?.runId) throw new Error('回测创建响应缺少 runId');
      message.success('回测任务已提交');
      navigate(`/backtests/${encodeURIComponent(response.runId)}`);
    } catch (error) {
      const detail = getBacktestActionError(error, '回测提交失败');
      if (detail.code === 'POINTS_INSUFFICIENT') {
        setPointsError(detail.message);
      } else {
        setSubmitError(detail);
      }
    } finally {
      setSubmitting(false);
    }
  };

  const availablePoints = quote?.pointsBalance?.availablePoints ?? quote?.availablePoints;
  const heldPoints = quote?.pointsBalance?.heldPoints ?? quote?.heldPoints;
  const pricingVersion = quote?.pricingPolicyVersion ?? quote?.policyVersion;

  return (
    <div className="bt-create">
      <div className="bt-create-toolbar">
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/my-strategies')}>返回策略</Button>
        <Button icon={<UnorderedListOutlined />} onClick={() => navigate('/backtests')}>运行列表</Button>
      </div>

      <header className="bt-create-heading">
        <h1>创建回测任务</h1>
        <p>选定策略版本与数据集，确认区间和资金后获取报价，再提交运行。</p>
      </header>

      <div className="bt-create-alerts">
        {loadError && (
          <Alert
            type="error"
            showIcon
            message="回测目录加载失败"
            description={loadError}
            action={<Button size="small" icon={<ReloadOutlined />} onClick={() => setCatalogRetryKey((value) => value + 1)}>重试目录</Button>}
          />
        )}
        {datasetAccessError && (
          <Alert
            type="error"
            showIcon
            message="数据集权限不足"
            description={datasetAccessError}
            action={<Button size="small" icon={<ReloadOutlined />} onClick={() => setCatalogRetryKey((value) => value + 1)}>重试目录</Button>}
          />
        )}
        {pointsError && <Alert type="error" showIcon message="积分不足" description={pointsError} />}
        {quoteError && <Alert type="error" showIcon message="积分报价失败" description={renderActionError(quoteError)} />}
        {submitError && <Alert type="error" showIcon message="回测提交失败" description={renderActionError(submitError)} />}
        {!loading && !loadError && runnableVersions.length === 0 && (
          <Alert type="warning" showIcon message="暂无可运行的策略版本" description="请先创建或编辑一个策略版本，保存后即可发起回测。" />
        )}
        {!loading && datasets.length === 0 && !datasetAccessError && !datasetLoadError && (
          <Alert type="warning" showIcon message="暂无可用数据集版本" description="策略版本可以直接回测；当前缺少 ready 数据集。请先接入 stockdata 数据集目录并发布 ready 版本。" />
        )}
      </div>

      <div className="bt-create-sheet">
        <Form
          form={form}
          layout="vertical"
          disabled={loading}
          initialValues={{ dateRange: [DEFAULT_START, DEFAULT_END], initialCapital: 10000000, benchmark: '000300.SH' }}
          onValuesChange={() => {
            setQuote(null);
            setPointsError('');
            setQuoteError(null);
            setSubmitError(null);
          }}
          onFinish={handleSubmit}
        >
          <section className="bt-create-section">
            <h2>策略与数据</h2>
            <div className="bt-create-grid">
              <Form.Item label="策略" name="strategyId" rules={[{ required: true, message: '请选择策略' }]}>
                <Select placeholder="选择策略" onChange={handleStrategyChange} options={strategies.map((strategy) => ({ label: strategy.name, value: strategy.id }))} />
              </Form.Item>
              <Form.Item label="策略版本" name="strategyVersionId" rules={[{ required: true, message: '请选择策略版本' }]}>
                <Select
                  placeholder="选择版本"
                  disabled={Boolean(selectedStrategyId && selectedStrategyVersions.length === 0)}
                  options={(selectedStrategyId ? versionsByStrategy[selectedStrategyId] || [] : runnableVersions)
                    .map((version) => ({
                      label: `v${version.versionNo} · ${version.status === 'draft' ? '草稿' : '已发布'}`,
                      value: version.id
                    }))}
                />
              </Form.Item>
              <Form.Item label="数据集" name="datasetId" rules={[{ required: true, message: '请选择数据集' }]}>
                <Select disabled={!datasets.length} placeholder="选择 ready 数据集" onChange={(id) => {
                  datasetManualSelection.current = true;
                  setSelectedDatasetId(id || null);
                  const item = visibleDatasets.find((dataset) => dataset.id === id);
                  setSelectedDatasetVersion(item?.version || null);
                  form.setFieldValue('datasetVersion', item?.version);
                  form.setFieldValue('dateRange', normalizeDateRangeForDataset(form.getFieldValue('dateRange'), item));
                }} options={[...new Map(visibleDatasets.map((dataset) => [dataset.id, dataset])).values()].map((dataset) => ({ label: datasetChoiceLabel(dataset), value: dataset.id }))} />
              </Form.Item>
              <Form.Item label="数据集版本" name="datasetVersion" rules={[{ required: true, message: '请选择数据集版本' }]}>
                <Select disabled={!datasets.length} placeholder="选择版本" onChange={(version) => {
                  datasetManualSelection.current = true;
                  setSelectedDatasetVersion(version || null);
                  const item = visibleDatasets.find((dataset) => dataset.id === selectedDatasetId && dataset.version === version);
                  form.setFieldValue('dateRange', normalizeDateRangeForDataset(form.getFieldValue('dateRange'), item));
                }} options={visibleDatasets.filter((dataset) => !selectedDatasetId || dataset.id === selectedDatasetId).map((dataset) => ({ label: datasetVersionChoiceLabel(dataset), value: dataset.version }))} />
              </Form.Item>
            </div>
            {selectedDataset?.coverageStart && selectedDataset?.coverageEnd && (
              <div className="bt-create-coverage">
                <span>数据覆盖 <b>{selectedDataset.coverageStart}</b> 至 <b>{selectedDataset.coverageEnd}</b></span>
                <span>复权 <b>{adjustmentLabel(strategyEntryPoint === 'qwesdk_callback_v1'
                  ? 'hfq'
                  : selectedDataset.adjustmentMode)}</b></span>
              </div>
            )}
          </section>

          <section className="bt-create-section">
            <h2>运行参数</h2>
            <div className="bt-create-grid">
              <Form.Item className="bt-span-half" label="回测区间" name="dateRange" rules={[{ required: true, message: '请选择回测区间' }]}>
                <DatePicker.RangePicker
                  style={{ width: '100%' }}
                  disabledDate={(current) => {
                    if (!current || !selectedDataset) return false;
                    const start = dayjs(selectedDataset.coverageStart);
                    const end = dayjs(selectedDataset.coverageEnd);
                    return current.isBefore(start, 'day') || current.isAfter(end, 'day');
                  }}
                />
              </Form.Item>
              <Form.Item
                label="初始资金"
                name="initialCapital"
                rules={[{ required: true, message: '请输入初始资金' }]}
                extra={(
                  <Form.Item noStyle shouldUpdate={(prev, cur) => prev.initialCapital !== cur.initialCapital}>
                    {({ getFieldValue }) => {
                      const value = Number(getFieldValue('initialCapital'));
                      if (!Number.isFinite(value) || value <= 0) return null;
                      return <span>= {value.toLocaleString('zh-CN')} 元（{(value / 10000).toLocaleString('zh-CN')} 万元）</span>;
                    }}
                  </Form.Item>
                )}
              >
                <InputNumber min={1} precision={2} step={1000000} style={{ width: '100%' }} />
              </Form.Item>
              <Form.Item label="基准" name="benchmark" rules={[{ required: true, message: '请输入基准' }]}>
                <Input placeholder="例如 000300.SH" />
              </Form.Item>
              {/* 值仍留在表单里：提交时 validateFields 只回注册过的字段，
                  数据集过滤和口径推导也都在读它。只是不再让用户改。 */}
              <Form.Item name="strategyEntryPoint" hidden initialValue={DEFAULT_ENTRY_POINT}>
                <Input />
              </Form.Item>
            </div>
            <div className="bt-create-entry">
              <div className="bt-create-entry-head">
                <span className="bt-create-entry-label">策略运行方式</span>
                <b>{entryPointLabel}</b>
                <span className="bt-create-entry-note">{entryPointNote}</span>
              </div>
              <span className="bt-create-entry-help">{strategyEntryHelp}</span>
            </div>
          </section>

          <section className="bt-create-section">
            <h2>策略参数</h2>
            <p className="bt-create-hint">
              {strategyParams.length > 0
                ? '参数从策略代码中的 StrategyParams 自动解析；不改动就沿用代码里的默认值。'
                : '当前策略没有声明 StrategyParams，无需填写参数。'}
            </p>
            {strategyParams.length > 0 && (
              <div className="bt-params-grid">
                {strategyParams.map((parameter) => (
                  <Form.Item
                    key={parameter.name}
                    name={['strategyParams', parameter.name]}
                    label={parameter.description ? `${parameter.name} · ${parameter.description}` : parameter.name}
                    valuePropName={parameter.type === 'boolean' ? 'checked' : 'value'}
                  >
                    {parameter.type === 'number'
                      ? <InputNumber style={{ width: '100%' }} />
                      : parameter.type === 'boolean'
                        ? <Switch />
                        : <Input />}
                  </Form.Item>
                ))}
              </div>
            )}
          </section>

          <div className="bt-create-actions">
            <div className={`bt-create-quote${quote ? '' : ' empty'}`}>
              <span className="bt-create-quote-label">服务端积分报价</span>
              {quote ? (
                <>
                  <span className="bt-create-quote-value">{quote.quotedPoints ?? '--'} 积分</span>
                  <span className="bt-create-quote-meta">
                    可用 {availablePoints ?? '--'} · 冻结 {heldPoints ?? '--'}
                    {pricingVersion ? ` · 规则 ${pricingVersion}` : ''}
                  </span>
                </>
              ) : (
                <span className="bt-create-quote-value">补全表单后先获取报价</span>
              )}
            </div>
            <div className="bt-create-buttons">
              <Button icon={<CalculatorOutlined />} loading={submitting} disabled={!canSubmit} onClick={handleQuote}>获取积分报价</Button>
              <Button type="primary" htmlType="submit" icon={<PlayCircleOutlined />} loading={submitting} disabled={!canSubmit}>提交回测</Button>
            </div>
          </div>
        </Form>
      </div>

      {submittedRun && (
        <div className="bt-create-done">
          <strong>回测任务已创建</strong>
          <p>任务 ID：<code>{submittedRun.runId}</code>，状态：{submittedRun.status}。</p>
          <Button onClick={() => navigate(`/backtests/${encodeURIComponent(submittedRun.runId)}`)}>查看运行详情</Button>
        </div>
      )}
    </div>
  );
}
