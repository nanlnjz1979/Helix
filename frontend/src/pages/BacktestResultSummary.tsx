import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Card, Col, Descriptions, Input, Row, Select, Space, Statistic, Table, Tabs, Tag, Typography } from 'antd';
import { ArrowLeftOutlined, DownloadOutlined, ReloadOutlined } from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import ReactECharts from 'echarts-for-react';
import { useNavigate, useParams } from 'react-router-dom';
import {
  BillingPending,
  QualityPersisting,
  ReportGenerating,
  TradeQuery,
  typedBacktestClient,
  type BacktestResult
} from '../services/typedHelixApi';
import type { components } from '../generated/helix-api';

const { Text, Title } = Typography;

type BacktestStatus = components['schemas']['Backtest']['status'];
type ResultSummary = Partial<Pick<
  BacktestResult['summary'],
  'endValue' | 'totalPnl' | 'totalReturn' | 'maxDrawdown' | 'tradeCount' | 'annualizedReturn' | 'sharpeRatio' | 'benchmarkReturn'
>>;
type ResultCurvePoint = {
  date: string;
  normalizedValue?: number | null;
  marketValue?: number | null;
};
type ReturnCandle = {
  date: string;
  open: number;
  high: number;
  low: number;
  close: number;
};
type ResultWarning = {
  code?: string;
  message?: string;
  severity?: string;
};
type ResultRuntime = Partial<BacktestResult['runtime']> & {
  qwesdkVersion?: string | null;
  datasetManifestHash?: string | null;
};
type ArtifactView = {
  available?: boolean;
  status?: string | null;
  format?: string | null;
  sizeBytes?: number | null;
  expiresAt?: string | null;
  downloadUrl?: string | null;
};
type ResultView = Omit<
  Partial<BacktestResult>,
  'runId' | 'status' | 'summary' | 'series' | 'warnings' | 'runtime' | 'artifacts'
> & {
  runId: string;
  status: BacktestStatus;
  summary?: ResultSummary;
  series?: {
    equityCurve?: ResultCurvePoint[];
    benchmarkCurve?: ResultCurvePoint[];
    drawdownCurve?: Array<{ date: string; drawdown?: number | null }>;
    returnCandles?: ReturnCandle[];
  };
  warnings?: ResultWarning[] | Record<string, string>;
  artifacts?: Record<string, ArtifactView> | null;
  runtime?: ResultRuntime;
  errorCode?: string | null;
  errorMessage?: string | null;
};
type BillingState = components['schemas']['BacktestBilling'] | BillingPending;
type UsageState = components['schemas']['BacktestResourceUsage'];
type TradeRow = components['schemas']['Trade'];
type TradePageState = components['schemas']['PageTrade'] & { error?: string };
type PositionRow = components['schemas']['PositionSnapshot']['items'][number];
type PositionState = Omit<components['schemas']['PositionSnapshot'], 'date'> & { date: string | null };
type ReportState = components['schemas']['BacktestReport'] | ReportGenerating;
type QualityState = components['schemas']['BacktestQualityReport'];
type QualityAlert = components['schemas']['BacktestQualityAlert'];
type DetailTabKey = 'overview' | 'trades' | 'positions';

function currentDevelopmentUserId(): string | undefined {
  try {
    const raw = window.localStorage.getItem('user');
    if (!raw) return undefined;
    const user = JSON.parse(raw) as { id?: string; userId?: string };
    return user.id || user.userId;
  } catch {
    return undefined;
  }
}

function numberOrDash(value: number | null | undefined, digits = 2): string {
  return value === null || value === undefined || Number.isNaN(Number(value)) ? '--' : Number(value).toLocaleString('zh-CN', { minimumFractionDigits: digits, maximumFractionDigits: digits });
}

function percentOrDash(value: number | null | undefined): string {
  return value === null || value === undefined || Number.isNaN(Number(value)) ? '--' : `${(Number(value) * 100).toFixed(2)}%`;
}

function shortHash(value: string | null | undefined): string {
  if (!value) return '--';
  if (value.length <= 22) return value;
  return `${value.slice(0, 16)}…${value.slice(-6)}`;
}

function bytesLabel(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '--';
  const bytes = Number(value);
  if (bytes < 1024) return `${bytes.toLocaleString('zh-CN')} 字节`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function resultErrorMessage(error: unknown): string {
  if (error && typeof error === 'object') {
    const responseData = 'response' in error
      && error.response
      && typeof error.response === 'object'
      && 'data' in error.response
      && error.response.data
      && typeof error.response.data === 'object'
      ? error.response.data as { message?: unknown; errorCode?: unknown }
      : undefined;
    if (typeof responseData?.message === 'string') return responseData.message;
    if (typeof responseData?.errorCode === 'string') return responseData.errorCode;
    if ('message' in error && typeof error.message === 'string') return error.message;
  }
  return '结果加载失败';
}

export default function BacktestResultSummary() {
  const { runId } = useParams<{ runId: string }>();
  const navigate = useNavigate();
  const [result, setResult] = useState<ResultView | null>(null);
  const [billing, setBilling] = useState<BillingState | null>(null);
  const [usage, setUsage] = useState<UsageState | null>(null);
  const [detailTab, setDetailTab] = useState<DetailTabKey>('trades');
  const [tradePage, setTradePage] = useState<TradePageState | null>(null);
  const [tradeLoading, setTradeLoading] = useState(false);
  const [tradeSymbol, setTradeSymbol] = useState('');
  const [tradeSide, setTradeSide] = useState<TradeQuery['side']>();
  const [positionSnapshot, setPositionSnapshot] = useState<PositionState | null>(null);
  const [positionDate, setPositionDate] = useState('');
  const [positionLoading, setPositionLoading] = useState(false);
  const [report, setReport] = useState<ReportState | null>(null);
  const [reportLoading, setReportLoading] = useState(false);
  const [reportError, setReportError] = useState('');
  const [quality, setQuality] = useState<QualityState | null>(null);
  const [qualityLoading, setQualityLoading] = useState(false);
  const [qualityError, setQualityError] = useState('');
  const [qualityExpanded, setQualityExpanded] = useState(false);
  const [artifactLoading, setArtifactLoading] = useState('');
  const [artifactError, setArtifactError] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const activeRunIdRef = useRef(runId);
  const resultRequestSequence = useRef(0);
  activeRunIdRef.current = runId;

  const loadResult = useCallback(async () => {
    const requestId = resultRequestSequence.current + 1;
    resultRequestSequence.current = requestId;
    const requestRunId = runId;
    setLoading(true);
    setError('');
    if (!runId) {
      setResult(null);
      setError('缺少回测 ID');
      setLoading(false);
      return;
    }
    try {
      const nextResult = await typedBacktestClient.getResult(runId, currentDevelopmentUserId()) as ResultView;
      if (requestId === resultRequestSequence.current && activeRunIdRef.current === requestRunId) setResult(nextResult);
    } catch (loadError) {
      if (requestId === resultRequestSequence.current && activeRunIdRef.current === requestRunId) {
        setResult(null);
        setError(resultErrorMessage(loadError));
      }
    } finally {
      if (requestId === resultRequestSequence.current && activeRunIdRef.current === requestRunId) setLoading(false);
    }
  }, [runId]);

  useEffect(() => { loadResult(); }, [loadResult]);

  const loadBilling = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    try {
      const nextBilling = await typedBacktestClient.getBilling(runId, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) setBilling(nextBilling);
    } catch {
      if (activeRunIdRef.current === requestRunId) setBilling(null);
    }
  }, [runId]);

  useEffect(() => { loadBilling(); }, [loadBilling]);

  const loadUsage = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    try {
      const nextUsage = await typedBacktestClient.getUsage(runId, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) setUsage(nextUsage);
    } catch {
      if (activeRunIdRef.current === requestRunId) setUsage(null);
    }
  }, [runId]);

  useEffect(() => { loadUsage(); }, [loadUsage]);

  const loadQuality = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    setQualityLoading(true);
    setQualityError('');
    try {
      const response = await typedBacktestClient.getQuality(runId, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) {
        if ('status' in response && response.status === 'persisting') {
          setQuality(null);
        } else if ('qualityStatus' in response) {
          setQuality(response as QualityState);
        } else {
          setQuality(null);
        }
      }
    } catch (loadError) {
      if (activeRunIdRef.current === requestRunId) {
        setQuality(null);
        setQualityError(resultErrorMessage(loadError));
      }
    } finally {
      if (activeRunIdRef.current === requestRunId) setQualityLoading(false);
    }
  }, [runId]);

  useEffect(() => {
    if (result?.status === 'succeeded') loadQuality();
  }, [loadQuality, result?.status]);

  const generateReport = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    setReportLoading(true);
    setReportError('');
    try {
      const nextReport = await typedBacktestClient.generateReport(runId, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) setReport(nextReport);
    } catch (reportLoadError) {
      if (activeRunIdRef.current === requestRunId) setReportError(resultErrorMessage(reportLoadError));
    } finally {
      if (activeRunIdRef.current === requestRunId) setReportLoading(false);
    }
  }, [runId]);

  const loadTrades = useCallback(async (cursor: string | null = null) => {
    if (!runId) return;
    const requestRunId = runId;
    setTradeLoading(true);
    try {
      const nextTradePage = await typedBacktestClient.getTrades(runId, {
        cursor: cursor || undefined,
        pageSize: 50,
        symbol: tradeSymbol || undefined,
        side: tradeSide || undefined
      }, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) setTradePage(nextTradePage);
    } catch (loadError) {
      if (activeRunIdRef.current === requestRunId) setTradePage({ items: [], nextCursor: null, hasNext: false, error: resultErrorMessage(loadError) });
    } finally {
      if (activeRunIdRef.current === requestRunId) setTradeLoading(false);
    }
  }, [runId, tradeSide, tradeSymbol]);

  const loadPositions = useCallback(async () => {
    if (!runId) return;
    const requestRunId = runId;
    setPositionLoading(true);
    try {
      const nextPositionSnapshot = await typedBacktestClient.getPositions(runId, positionDate || undefined, currentDevelopmentUserId());
      if (activeRunIdRef.current === requestRunId) setPositionSnapshot(nextPositionSnapshot);
    } catch (loadError) {
      if (activeRunIdRef.current === requestRunId) setPositionSnapshot({ date: positionDate || null, items: [], capabilityMessage: resultErrorMessage(loadError) });
    } finally {
      if (activeRunIdRef.current === requestRunId) setPositionLoading(false);
    }
  }, [positionDate, runId]);

  useEffect(() => {
    if (detailTab === 'trades' && result?.status === 'succeeded') loadTrades();
    if (detailTab === 'positions' && result?.status === 'succeeded') loadPositions();
  }, [detailTab, loadPositions, loadTrades, result?.status]);

  const summary = result?.summary || {};
  const equityCurve = useMemo<ResultCurvePoint[]>(() => result?.series?.equityCurve || [], [result]);
  const benchmarkCurve = useMemo<ResultCurvePoint[]>(() => result?.series?.benchmarkCurve || [], [result]);
  const returnCandles = useMemo<ReturnCandle[]>(() => result?.series?.returnCandles || [], [result]);
  const returnCandleOption = useMemo(() => {
    const percent = (value: number) => `${(Number(value) * 100).toFixed(2)}%`;
    return {
      tooltip: {
        trigger: 'axis',
        axisPointer: { type: 'cross' },
        formatter(params: Array<{ name?: string; data?: number[] }>) {
          const point = params?.[0];
          const data = point?.data || [];
          return [
            point?.name || '',
            `开 ${percent(data[0] ?? 0)}`,
            `收 ${percent(data[1] ?? 0)}`,
            `低 ${percent(data[2] ?? 0)}`,
            `高 ${percent(data[3] ?? 0)}`
          ].join('<br/>');
        }
      },
      grid: { left: 8, right: 16, top: 24, bottom: 8, containLabel: true },
      xAxis: { type: 'category', data: returnCandles.map((candle) => candle.date) },
      yAxis: { type: 'value', scale: true, axisLabel: { formatter: (value: number) => percent(value) } },
      series: [{
        name: '累计收益率',
        type: 'candlestick',
        data: returnCandles.map((candle) => [candle.open, candle.close, candle.low, candle.high]),
        itemStyle: { color: '#cf1322', color0: '#389e0d', borderColor: '#cf1322', borderColor0: '#389e0d' }
      }]
    };
  }, [returnCandles]);
  const chartOption = useMemo(() => {
    const dates = [...new Set([...equityCurve, ...benchmarkCurve].map((point) => point.date).filter(Boolean))];
    return {
      tooltip: {
        trigger: 'axis',
        valueFormatter: (value: number | string) => value === null || value === undefined || value === '' ? '--' : Number(value).toFixed(2)
      },
      legend: { data: ['账户净值', '基准净值'] },
      xAxis: { type: 'category', data: dates },
      yAxis: {
        type: 'value',
        scale: true,
        axisLabel: { formatter: (value: number) => Number(value).toFixed(2) }
      },
      grid: { left: 8, right: 16, top: 32, bottom: 8, containLabel: true },
      series: [
        { name: '账户净值', type: 'line', showSymbol: false, data: dates.map((date) => equityCurve.find((point) => point.date === date)?.normalizedValue ?? null) },
        { name: '基准净值', type: 'line', showSymbol: false, data: dates.map((date) => benchmarkCurve.find((point) => point.date === date)?.normalizedValue ?? null) }
      ]
    };
  }, [benchmarkCurve, equityCurve]);

  if (loading) return <Card loading title="回测结果" />;
  if (error) return <Card title="回测结果"><Alert type="error" showIcon message="结果加载失败" description={error} action={<Button icon={<ReloadOutlined />} onClick={loadResult}>重试</Button>} /></Card>;
  if (!result || result.status === 'persisting' || result.status === 'queued' || result.status === 'running') {
    return <Card title="回测结果"><Alert type="info" showIcon message="结果生成中" description={`回测 ${runId} 尚未完成结果持久化。`} action={<Button icon={<ReloadOutlined />} onClick={loadResult}>刷新</Button>} /></Card>;
  }
  if (result.status !== 'succeeded') {
    return <Card title="回测结果"><Alert type="error" showIcon message="回测结果不可用" description={result.errorMessage || result.errorCode || `任务状态：${result.status || '未知'}`} /></Card>;
  }

  const qualityStatusLabels = {
    passed: { text: '通过', color: 'success' },
    passed_with_warnings: { text: '有一般告警', color: 'warning' },
    blocked: { text: '阻断', color: 'error' },
    unavailable: { text: '不可用', color: 'default' }
  };
  const qualityStatusKey: QualityState['qualityStatus'] = quality?.qualityStatus || 'passed';
  const qualityStatus = qualityStatusLabels[qualityStatusKey];
  const qualityAlerts: QualityAlert[] = quality ? quality.alerts : [];
  const warningRows: ResultWarning[] = Array.isArray(result.warnings)
    ? result.warnings
    : Object.entries(result.warnings || {}).map(([code, message]) => ({ code, message }));
  const artifactRows: Array<[string, ArtifactView]> = Array.isArray(result.artifacts)
    ? result.artifacts.map((artifact, index) => [artifact?.name || `artifact-${index + 1}`, artifact as ArtifactView])
    : Object.entries(result.artifacts || {}) as Array<[string, ArtifactView]>;
  const downloadArtifact = async (name: string, artifact: ArtifactView) => {
    if (!runId || artifact.status !== 'available' || !artifact.downloadUrl) return;
    setArtifactLoading(name);
    setArtifactError('');
    try {
      const blob = await typedBacktestClient.downloadArtifact(runId, name, currentDevelopmentUserId());
      const objectUrl = URL.createObjectURL(blob);
      const anchor = document.createElement('a');
      anchor.href = objectUrl;
      anchor.download = name;
      document.body.appendChild(anchor);
      anchor.click();
      anchor.remove();
      URL.revokeObjectURL(objectUrl);
    } catch (downloadError) {
      setArtifactError(resultErrorMessage(downloadError));
    } finally {
      setArtifactLoading('');
    }
  };
  const tradeRows = tradePage?.items || [];
  const positionRows = positionSnapshot?.items || [];
  const detailTabs = [
    {
      key: 'trades',
      label: '交易明细',
      children: (
        <Space direction="vertical" style={{ width: '100%' }}>
          <Space wrap>
            <Input aria-label="交易标的" placeholder="按标的筛选" value={tradeSymbol} onChange={(event) => setTradeSymbol(event.target.value)} />
            <Select aria-label="交易方向" allowClear placeholder="全部方向" value={tradeSide} onChange={setTradeSide} options={[{ value: 'buy', label: '买入' }, { value: 'sell', label: '卖出' }]} style={{ width: 120 }} />
            <Button onClick={() => loadTrades()} loading={tradeLoading}>查询</Button>
          </Space>
          {tradePage?.error && <Alert type="error" message={tradePage.error} />}
          <Table
            rowKey="tradeId"
            loading={tradeLoading}
            pagination={false}
            dataSource={tradeRows}
            locale={{ emptyText: '暂无交易明细' }}
            columns={[
              { title: '成交时间', dataIndex: 'executedAt' },
              { title: '标的', dataIndex: 'symbol' },
              { title: '方向', dataIndex: 'side', render: (value) => value === 'buy' ? '买入' : value === 'sell' ? '卖出' : value },
              { title: '数量', dataIndex: 'quantity' },
              { title: '价格', dataIndex: 'price' },
              { title: '净现金流', dataIndex: 'netCashFlow' }
            ]}
          />
          {tradePage?.hasNext && <Button onClick={() => loadTrades(tradePage.nextCursor)}>加载下一页</Button>}
        </Space>
      )
    },
    {
      key: 'positions',
      label: '持仓快照',
      children: (
        <Space direction="vertical" style={{ width: '100%' }}>
          <Space>
            <label htmlFor="position-date">日期</label>
            <input id="position-date" aria-label="持仓日期" type="date" value={positionDate} onChange={(event) => setPositionDate(event.target.value)} />
            <Button onClick={loadPositions} loading={positionLoading}>查询</Button>
          </Space>
          {positionSnapshot?.capabilityMessage && <Alert type="info" message={positionSnapshot.capabilityMessage} />}
          <Table
            rowKey="symbol"
            loading={positionLoading}
            pagination={false}
            dataSource={positionRows}
            locale={{ emptyText: '暂无持仓' }}
            columns={[
              { title: '标的', dataIndex: 'symbol' },
              { title: '名称', dataIndex: 'name' },
              { title: '数量', dataIndex: 'quantity' },
              { title: '市值', dataIndex: 'marketValue' },
              { title: '成本', dataIndex: 'costBasis' },
              { title: '未实现盈亏', dataIndex: 'unrealizedPnl' },
              { title: '权重', dataIndex: 'weight' }
            ]}
          />
        </Space>
      )
    }
  ];
  const sdkLabel = result.runtime?.sdkVersion || result.runtime?.qwesdkVersion;
  const datasetLabel = result.runtime?.dataSetVersion || result.runtime?.datasetManifestHash;
  const imageLabel = result.runtime?.workerImageDigest;
  const hasRuntime = Boolean(sdkLabel || datasetLabel || imageLabel);
  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Space wrap>
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(`/backtests/${encodeURIComponent(runId || '')}`)}>返回运行详情</Button>
        <Title level={3} style={{ margin: 0 }}>回测结果</Title>
        <Tag color="success">已完成</Tag>
        <Button type="primary" onClick={generateReport} loading={reportLoading}>生成报告</Button>
      </Space>
      {reportError && <Alert type="error" showIcon message="报告生成失败" description={reportError} action={<Button onClick={generateReport}>重试</Button>} />}
      {report?.status === 'READY' && <Card title="报告预览"><Alert type="success" showIcon message="报告已生成" description={`报告校验和：${report.sha256 || '--'}`} /><iframe title="报告预览" srcDoc={report.content || ''} sandbox="" style={{ width: '100%', minHeight: 480, border: '1px solid #d9d9d9', marginTop: 16 }} /></Card>}
      <Card title="核心指标" extra={<Text type="secondary">任务 ID：{result.runId || runId}</Text>}>
        <Row gutter={[16, 16]}>
          <Col xs={12} md={6}><Statistic title="结束资产" value={numberOrDash(summary.endValue)} /></Col>
          <Col xs={12} md={6}><Statistic title="总收益" value={numberOrDash(summary.totalPnl)} /></Col>
          <Col xs={12} md={6}><Statistic title="收益率" value={percentOrDash(summary.totalReturn)} /></Col>
          <Col xs={12} md={6}><Statistic title="最大回撤" value={percentOrDash(summary.maxDrawdown)} /></Col>
          <Col xs={12} md={6}><Statistic title="交易次数" value={summary.tradeCount ?? '--'} /></Col>
          {summary.annualizedReturn != null && <Col xs={12} md={6}><Statistic title="年化收益" value={percentOrDash(summary.annualizedReturn)} /></Col>}
          {summary.sharpeRatio != null && <Col xs={12} md={6}><Statistic title="夏普比率" value={numberOrDash(summary.sharpeRatio)} /></Col>}
          {summary.benchmarkReturn != null && <Col xs={12} md={6}><Statistic title="基准收益" value={percentOrDash(summary.benchmarkReturn)} /></Col>}
        </Row>
      </Card>
      {returnCandles.length > 0 && (
        <Card title="收益K线">
          <div data-testid="return-candle-chart">
            <ReactECharts option={returnCandleOption} style={{ height: 360 }} />
          </div>
        </Card>
      )}
      {(equityCurve.length > 0 || benchmarkCurve.length > 0) && (
        <Card title="净值曲线">
          <ReactECharts option={chartOption} style={{ height: 360 }} />
          {equityCurve.length > 0 && <Text type="secondary">数据点：{equityCurve[0].date} 至 {equityCurve[equityCurve.length - 1].date}</Text>}
        </Card>
      )}
      <Card title="结果明细">
        <Tabs activeKey={detailTab} onChange={(activeKey) => setDetailTab(activeKey as DetailTabKey)} items={detailTabs} />
      </Card>
      <Card title="结果产物">
        {artifactError && <Alert type="error" showIcon message="产物下载失败" description={artifactError} />}
        {artifactRows.length === 0 ? (
          <Text type="secondary">暂无可用产物</Text>
        ) : (
          <Table
            rowKey="name"
            pagination={false}
            dataSource={artifactRows.map(([name, artifact]) => ({ name, ...artifact }))}
            columns={[
              { title: '名称', dataIndex: 'name' },
              { title: '状态', dataIndex: 'status', render: (value, row) => value || (row.available ? 'available' : '--') },
              { title: '格式', dataIndex: 'format', render: (value) => value || '--' },
              { title: '大小', dataIndex: 'sizeBytes', render: (value) => value === null || value === undefined ? '--' : `${Number(value).toLocaleString('zh-CN')} 字节` },
              { title: '过期时间', dataIndex: 'expiresAt', render: (value) => value || '--' },
              {
                title: '操作',
                key: 'action',
                render: (_value, row) => row.status === 'available' && row.downloadUrl
                  ? <Button icon={<DownloadOutlined />} loading={artifactLoading === row.name}
                      onClick={() => downloadArtifact(row.name, row)}>下载</Button>
                  : null
              }
            ]}
          />
        )}
      </Card>
      {(qualityLoading || qualityError || quality) && <Card title="数据质量" extra={quality && <Tag color={qualityStatus.color}>{qualityStatus.text}</Tag>}>
        {qualityLoading && <Text type="secondary">质量报告加载中...</Text>}
        {!qualityLoading && qualityError && <Alert type="error" showIcon message="质量报告加载失败" description={qualityError} action={<Button onClick={loadQuality}>重试质量报告</Button>} />}
        {!qualityLoading && !qualityError && quality && (
          <Space direction="vertical" style={{ width: '100%' }}>
            <Space wrap>
              <Text>数据集版本：{quality.datasetVersion || '--'}</Text>
              <Text>告警：{quality.totalCount ?? 0}</Text>
              <Text>一般：{quality.warningCount ?? 0}</Text>
              <Text>阻断：{quality.blockingCount ?? 0}</Text>
            </Space>
            {qualityAlerts.length > 0 && <Button onClick={() => setQualityExpanded((expanded) => !expanded)}>{qualityExpanded ? '收起告警' : '查看告警'}</Button>}
            {qualityExpanded && <Table
              rowKey={(row) => row.code}
              pagination={false}
              dataSource={qualityAlerts}
              columns={[
                { title: '代码', dataIndex: 'code' },
                { title: '级别', dataIndex: 'severity' },
                { title: '说明', dataIndex: 'message' },
                { title: '影响', dataIndex: 'impact', render: (value) => value || '--' },
                { title: '标的', dataIndex: 'symbols', render: (value) => Array.isArray(value) && value.length ? value.join(', ') : '--' },
                { title: '日期', dataIndex: 'dates', render: (value) => Array.isArray(value) && value.length ? value.join(', ') : '--' }
              ]}
            />}
            {qualityAlerts.length === 0 && <Text type="secondary">未发现质量告警。</Text>}
          </Space>
        )}
      </Card>}
      {hasRuntime && (
        <Card title="运行环境">
          <Descriptions size="small" column={{ xs: 1, sm: 2, md: 3 }}>
            {sdkLabel && <Descriptions.Item label="QWeSDK">{`QWeSDK ${sdkLabel}`}</Descriptions.Item>}
            {datasetLabel && <Descriptions.Item label="数据集版本"><span title={datasetLabel}>{result.runtime?.dataSetVersion || shortHash(datasetLabel)}</span></Descriptions.Item>}
            {imageLabel && <Descriptions.Item label="镜像摘要"><span title={imageLabel}>{shortHash(imageLabel)}</span></Descriptions.Item>}
          </Descriptions>
        </Card>
      )}
      {usage && (usage.cpuSeconds !== undefined || usage.durationMs !== undefined || usage.peakMemoryBytes !== undefined) && (
        <Card title="资源用量">
          <Descriptions size="small" column={{ xs: 1, sm: 2, md: 4 }}>
            <Descriptions.Item label="CPU 秒">{usage.cpuSeconds ?? '--'}</Descriptions.Item>
            <Descriptions.Item label="峰值内存">{bytesLabel(usage.peakMemoryBytes)}</Descriptions.Item>
            <Descriptions.Item label="运行时长">{usage.durationMs == null ? '--' : `${(Number(usage.durationMs) / 1000).toFixed(1)} 秒`}</Descriptions.Item>
            <Descriptions.Item label="输出大小">{bytesLabel(usage.outputBytes)}</Descriptions.Item>
          </Descriptions>
        </Card>
      )}
      {billing && billing.status !== 'pending' && (
        <Card title="积分结算">
          <Space direction="vertical">
            <span>状态：{billing.status === 'SETTLED' ? '已结算' : billing.status === 'REFUNDED' ? '已退款' : billing.status}</span>
            {billing.status === 'SETTLED' && <span>实际扣减：{billing.actualPoints ?? '--'}</span>}
            {billing.status === 'SETTLED' && <span>释放冻结：{billing.releasedPoints ?? '--'}</span>}
            {billing.status === 'REFUNDED' && <span>退款积分：{billing.refundedPoints ?? '--'}</span>}
          </Space>
        </Card>
      )}
      {warningRows.length > 0 && (
        <Card title="结果告警">
          <Table rowKey={(row: ResultWarning) => row.code || row.message || 'warning'} pagination={false} dataSource={warningRows} columns={[{ title: '代码', dataIndex: 'code' }, { title: '说明', dataIndex: 'message' }, { title: '级别', dataIndex: 'severity', render: (value) => value || 'warning' }]} />
        </Card>
      )}
    </Space>
  );
}
