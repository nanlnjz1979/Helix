import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Col, Empty, Row, Select, Space, Tooltip, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { ArrowLeftOutlined, ReloadOutlined, SwapOutlined } from '@ant-design/icons';
import ReactECharts from 'echarts-for-react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { typedBacktestClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

function currentDevelopmentUserId() {
  try {
    const raw = localStorage.getItem('user');
    if (!raw) return undefined;
    const user = JSON.parse(raw);
    return user?.id || user?.userId;
  } catch {
    return undefined;
  }
}

function percentOrDash(value) {
  return value === null || value === undefined || Number.isNaN(Number(value))
    ? '--'
    : `${(Number(value) * 100).toFixed(2)}%`;
}

function numberOrDash(value) {
  return value === null || value === undefined || Number.isNaN(Number(value))
    ? '--'
    : Number(value).toFixed(2);
}

function errorMessage(error) {
  return error?.response?.data?.message
    || error?.response?.data?.errorCode
    || error?.message
    || '比较失败，请稍后重试';
}

function formatCreatedAt(value) {
  if (!value) return '时间未知';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '时间未知' : date.toLocaleString('zh-CN');
}

function snapshotOf(run) {
  return run?.requestSnapshot || {};
}

function runDateRange(run) {
  const range = snapshotOf(run).dateRange || {};
  return range.start && range.end ? `${range.start} 至 ${range.end}` : '日期区间未知';
}

const ADJUSTMENT_LABELS = { none: '不复权', qfq: '前复权', hfq: '后复权' };

function adjustmentLabel(mode) {
  if (typeof mode !== 'string' || !mode.trim()) return '';
  return ADJUSTMENT_LABELS[mode] || mode.trim();
}

function runDataset(run) {
  const dataset = snapshotOf(run).dataset || {};
  const frozen = typeof dataset.displayName === 'string' ? dataset.displayName.trim() : '';
  const catalog = typeof run?.datasetDisplayName === 'string' ? run.datasetDisplayName.trim() : '';
  const name = frozen || (catalog ? `${catalog}（当前目录）` : dataset.id);
  const version = dataset.version ? `版本 ${dataset.version}` : '';
  const parts = [name, adjustmentLabel(dataset.adjustmentMode), version].filter(Boolean);
  return parts.length ? parts.join(' · ') : '数据集未知';
}

function strategyIdentity(run) {
  const snapshot = snapshotOf(run);
  const version = snapshot.strategyVersionNo ? `v${snapshot.strategyVersionNo}` : '';
  const versionId = run?.strategyVersionId || snapshot.strategyVersionId;
  const frozen = typeof snapshot.strategyName === 'string' ? snapshot.strategyName.trim() : '';
  if (frozen) return version ? `${frozen} · ${version}` : frozen;
  const catalog = typeof run?.strategyName === 'string' ? run.strategyName.trim() : '';
  if (catalog) return version ? `${catalog}（当前目录） · ${version}` : `${catalog}（当前目录）`;
  return versionId ? `策略名称未保存 · ${versionId}` : '策略名称未保存';
}

function runStrategy(run) {
  return run ? strategyIdentity(run) : '';
}

function runLabel(run) {
  return [run.runId, strategyIdentity(run), runDateRange(run), runDataset(run), formatCreatedAt(run.createdAt)]
    .filter(Boolean)
    .join(' ');
}

function RunChoice({ run }) {
  return (
    <span style={{ display: 'flex', flexDirection: 'column', gap: 2, minWidth: 0 }}>
      <span style={{ fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace', fontWeight: 650 }}>{run.runId}</span>
      <span style={{ color: '#5C6B7A', fontSize: 12 }}>
        {strategyIdentity(run)} · {runDateRange(run)} · {runDataset(run)} · {formatCreatedAt(run.createdAt)}
      </span>
    </span>
  );
}

function curveIntegrityWarnings(comparison) {
  const points = comparison?.series?.equityCurve;
  if (!Array.isArray(points) || !points.length) return [];
  return ['left', 'right'].flatMap((side) => {
    const label = side === 'left' ? '左侧' : '右侧';
    const values = points
      .map((point) => point?.[side] === null || point?.[side] === undefined ? NaN : Number(point[side]))
      .filter(Number.isFinite);
    if (!values.length) return [];

    const warnings = [];
    if (Math.abs(values[0] - 1) > 0.01) {
      warnings.push(`${label}回测净值曲线起点不是 1，结果口径需核查。`);
    }
    const totalReturn = Number(comparison?.[side]?.summary?.totalReturn);
    if (Number.isFinite(totalReturn) && Math.abs(values[values.length - 1] - (1 + totalReturn)) > 0.01) {
      warnings.push(`${label}回测净值曲线与收益摘要不一致，请查看回测详情核实。`);
    }
    return warnings;
  });
}

function comparisonMetricRows(comparison) {
  const metrics = [
    { key: 'totalReturn', label: '收益率', format: 'percent' },
    { key: 'annualizedReturn', label: '年化收益', format: 'percent' },
    { key: 'maxDrawdown', label: '最大回撤', format: 'percent' },
    { key: 'sharpeRatio', label: '夏普比率', format: 'ratio' },
    { key: 'tradeCount', label: '交易数', format: 'count' }
  ];
  return metrics.map((metric) => {
    const left = comparison?.left?.summary?.[metric.key];
    const right = comparison?.right?.summary?.[metric.key];
    return {
      key: metric.key,
      metric: metric.label,
      left: metricValue(left, metric.format),
      right: metricValue(right, metric.format),
      delta: metricDelta(left, right, metric.format)
    };
  });
}

function metricValue(value, format) {
  if (value === null || value === undefined || !Number.isFinite(Number(value))) return '--';
  if (format === 'percent') return percentOrDash(value);
  if (format === 'count') return String(Math.trunc(Number(value)));
  return numberOrDash(value);
}

function metricDelta(left, right, format) {
  if (left === null || left === undefined || right === null || right === undefined
      || !Number.isFinite(Number(left)) || !Number.isFinite(Number(right))) return '--';
  const delta = Number(right) - Number(left);
  const prefix = delta > 0 ? '+' : '';
  if (format === 'percent') return `${prefix}${(delta * 100).toFixed(2)} 个百分点`;
  if (format === 'count') return `${prefix}${Math.trunc(delta)}`;
  return `${prefix}${delta.toFixed(2)}`;
}

function diffRows(diff) {
  return Object.entries(diff || {}).map(([path, values]) => ({
    key: path,
    path,
    left: values?.left ?? '--',
    right: values?.right ?? '--'
  }));
}

function curveOption(series, title, valueFormatter, axisName, sideLabels) {
  const points = Array.isArray(series) ? series : [];
  const dates = points.map((point) => point.date).filter(Boolean);
  return {
    title: { text: title, left: 'center', textStyle: { fontSize: 14 } },
    tooltip: { trigger: 'axis', valueFormatter },
    legend: { data: sideLabels, bottom: 0 },
    grid: { left: 48, right: 24, top: 48, bottom: 48 },
    xAxis: { type: 'category', data: dates },
    yAxis: {
      type: 'value',
      scale: true,
      name: axisName,
      axisLabel: { formatter: valueFormatter }
    },
    series: [
      { name: sideLabels[0], type: 'line', showSymbol: false, data: points.map((point) => point.left ?? null) },
      { name: sideLabels[1], type: 'line', showSymbol: false, data: points.map((point) => point.right ?? null) }
    ]
  };
}

export default function BacktestComparison() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const [leftRunId, setLeftRunId] = useState('');
  const [rightRunId, setRightRunId] = useState('');
  const [runs, setRuns] = useState([]);
  const [runsLoading, setRunsLoading] = useState(true);
  const [runsError, setRunsError] = useState('');
  const [comparison, setComparison] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const loadRuns = useCallback(() => {
    setRunsLoading(true);
    setRunsError('');
    const loadedRuns = [];
    const seenCursors = new Set();
    let cursor;
    const loadPages = async () => {
      while (true) {
        const page = await typedBacktestClient.listRuns({
          status: 'succeeded',
          pageSize: 200,
          ...(cursor ? { cursor } : {})
        });
        loadedRuns.push(...(page?.items || []));
        if (!page?.page?.hasNext) {
          setRuns(loadedRuns);
          return;
        }
        const nextCursor = page.page.nextCursor;
        if (!nextCursor || seenCursors.has(nextCursor)) {
          throw new Error('回测列表分页游标异常，请稍后重试');
        }
        seenCursors.add(nextCursor);
        cursor = nextCursor;
      }
    };
    return loadPages()
      .catch((loadError) => {
        setRuns([]);
        setRunsError(errorMessage(loadError));
      })
      .finally(() => setRunsLoading(false));
  }, []);

  useEffect(() => {
    loadRuns();
  }, [loadRuns]);

  useEffect(() => {
    const requested = searchParams.get('left');
    if (!requested || leftRunId) return;
    if (runs.some((run) => run.runId === requested)) setLeftRunId(requested);
  }, [leftRunId, runs, searchParams]);

  const leftRun = runs.find((run) => run.runId === leftRunId);
  const rightRun = runs.find((run) => run.runId === rightRunId);
  const sideLabels = [runStrategy(leftRun) || 'A 回测', runStrategy(rightRun) || 'B 回测'];

  const submit = async () => {
    const left = leftRunId.trim();
    const right = rightRunId.trim();
    if (!left || !right || left === right) {
      setError('请选择两个不同的已完成回测');
      setComparison(null);
      return;
    }
    setLoading(true);
    setError('');
    try {
      setComparison(await typedBacktestClient.compareRuns(left, right, currentDevelopmentUserId()));
    } catch (requestError) {
      setComparison(null);
      setError(errorMessage(requestError));
    } finally {
      setLoading(false);
    }
  };

  const parameterRows = useMemo(() => diffRows(comparison?.parameterDiff), [comparison]);
  const environmentRows = useMemo(() => diffRows(comparison?.environmentDiff), [comparison]);
  const metricRows = useMemo(() => comparisonMetricRows(comparison), [comparison]);
  const resultWarnings = useMemo(() => curveIntegrityWarnings(comparison), [comparison]);
  const equityOption = useMemo(
    () => curveOption(comparison?.series?.equityCurve, '净值曲线', (value) => Number(value).toFixed(2), '相对净值', sideLabels),
    [comparison, sideLabels[0], sideLabels[1]]
  );
  const drawdownOption = useMemo(
    () => curveOption(comparison?.series?.drawdownCurve, '回撤曲线', (value) => percentOrDash(value), '回撤', sideLabels),
    [comparison, sideLabels[0], sideLabels[1]]
  );

  const changeRun = (side, value) => {
    if (side === 'left') setLeftRunId(value);
    else setRightRunId(value);
    setComparison(null);
    setError('');
  };

  const swapRuns = () => {
    setLeftRunId(rightRunId);
    setRightRunId(leftRunId);
    setComparison(null);
    setError('');
  };

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Space>
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/backtest')}>返回回测</Button>
        <Title level={3} style={{ margin: 0 }}>回测比较</Title>
      </Space>

      <Card title="选择回测">
        {runsError && (
          <Alert
            type="error"
            showIcon
            message="已完成回测加载失败"
            description={runsError}
            style={{ marginBottom: 12 }}
            action={<Button size="small" icon={<ReloadOutlined />} onClick={loadRuns}>重试</Button>}
          />
        )}
        <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'end', gap: 12 }}>
          <div style={{ flex: '1 1 300px', minWidth: 240, maxWidth: 520 }}>
            <label htmlFor="left-run">左侧回测 A</label>
            <Select
              id="left-run"
              aria-label="左侧回测"
              showSearch
              virtual={false}
              filterOption={(input, option) => String(option?.label || '').toLowerCase().includes(input.trim().toLowerCase())}
              optionRender={(option) => <RunChoice run={option.data.run} />}
              placeholder={runsLoading ? '正在加载已完成回测' : '搜索完整回测 ID、策略、日期或数据集'}
              value={leftRunId || undefined}
              onChange={(value) => changeRun('left', value)}
              disabled={runsLoading || Boolean(runsError)}
              options={runs.map((run) => ({
                value: run.runId,
                label: runLabel(run),
                run,
                disabled: run.runId === rightRunId
              }))}
              style={{ width: '100%', marginTop: 4 }}
            />
          </div>
          <Tooltip title="交换左右回测">
            <Button
              aria-label="交换左右回测"
              icon={<SwapOutlined />}
              onClick={swapRuns}
              disabled={!leftRunId && !rightRunId}
            />
          </Tooltip>
          <div style={{ flex: '1 1 300px', minWidth: 240, maxWidth: 520 }}>
            <label htmlFor="right-run">右侧回测 B</label>
            <Select
              id="right-run"
              aria-label="右侧回测"
              showSearch
              virtual={false}
              filterOption={(input, option) => String(option?.label || '').toLowerCase().includes(input.trim().toLowerCase())}
              optionRender={(option) => <RunChoice run={option.data.run} />}
              placeholder={runsLoading ? '正在加载已完成回测' : '搜索完整回测 ID、策略、日期或数据集'}
              value={rightRunId || undefined}
              onChange={(value) => changeRun('right', value)}
              disabled={runsLoading || Boolean(runsError)}
              options={runs.map((run) => ({
                value: run.runId,
                label: runLabel(run),
                run,
                disabled: run.runId === leftRunId
              }))}
              style={{ width: '100%', marginTop: 4 }}
            />
          </div>
          <Button type="primary" onClick={submit} loading={loading} disabled={runsLoading || runs.length < 2 || !leftRunId || !rightRunId || leftRunId === rightRunId}>开始比较</Button>
        </div>
        {(leftRun || rightRun) && (
          <Row gutter={[12, 12]} style={{ marginTop: 12 }}>
            {[['A', leftRun], ['B', rightRun]].map(([side, run]) => (
              <Col xs={24} md={12} key={side}>
                {run ? (
                  <section aria-label={`${side} 回测信息`} style={{ borderLeft: '2px solid #1A2332', padding: '4px 10px' }}>
                    <Text strong>{side} · {runStrategy(run)}</Text>
                    <br />
                    <Text type="secondary">{runDateRange(run)} · {runDataset(run)} · {formatCreatedAt(run.createdAt)}</Text>
                    <br />
                    <Text code copyable={{ text: run.runId }}>{run.runId}</Text>
                  </section>
                ) : (
                  <Text type="secondary">{side}：尚未选择回测</Text>
                )}
              </Col>
            ))}
          </Row>
        )}
        <Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
          {runsError
            ? '列表恢复后即可选择。'
            : runsLoading
              ? '正在读取你已完成的回测。'
              : runs.length < 2
                ? '至少需要两次已完成的回测。'
                : `共 ${runs.length} 次已完成回测。可按策略、日期、数据集或 ID 搜索；比较仅展示汇总指标，不返回全量交易。`}
          {' '}
          <Link to="/backtests">查看回测运行</Link>
        </Text>
      </Card>

      {error && (
        <Alert
          type="error"
          showIcon
          message="比较失败"
          description={error}
          action={<Button size="small" icon={<ReloadOutlined />} onClick={submit}>重试</Button>}
        />
      )}

      {!comparison && !error && (
        <Card><Empty description="从已完成的回测里选择左右两边" /></Card>
      )}

      {comparison && (
        <>
          {comparison.comparabilityWarnings?.length > 0 && (
            <Alert
              type="warning"
              showIcon
              message="可比性提示"
              description={(
                <ul style={{ margin: 0, paddingLeft: 20 }}>
                  {comparison.comparabilityWarnings.map((warning) => <li key={warning}>{warning}</li>)}
                  {comparison.comparabilityWarnings.includes('回测日期区间不同') && leftRun && rightRun && (
                    <li>A 区间：{runDateRange(leftRun)}；B 区间：{runDateRange(rightRun)}。</li>
                  )}
                </ul>
              )}
            />
          )}

          {resultWarnings.length > 0 && (
            <Alert
              type="error"
              showIcon
              message="结果数据需核查"
              description={<ul style={{ margin: 0, paddingLeft: 20 }}>{resultWarnings.map((warning) => <li key={warning}>{warning}</li>)}</ul>}
            />
          )}

          <Card title="核心指标对照">
            <Text type="secondary">差值按 B - A 计算；收益率和回撤以百分点表示，不综合评选单一胜者。</Text>
            <Table
              rowKey="key"
              style={{ marginTop: 8 }}
              pagination={false}
              scroll={{ x: 620 }}
              dataSource={metricRows}
              columns={[
                { title: '指标', dataIndex: 'metric', width: 160 },
                { title: '左侧 A', dataIndex: 'left', align: 'right' },
                { title: '右侧 B', dataIndex: 'right', align: 'right' },
                { title: '差值 B - A', dataIndex: 'delta', align: 'right' }
              ]}
            />
          </Card>

          <Card title="曲线对照">
            <Row gutter={[16, 16]}>
              <Col xs={24} lg={12}>
                {comparison.series?.equityCurve?.length
                  ? <ReactECharts data-testid="equity-comparison-chart" option={equityOption} style={{ height: 320 }} />
                  : <Empty description="暂无净值曲线" />}
              </Col>
              <Col xs={24} lg={12}>
                {comparison.series?.drawdownCurve?.length
                  ? <ReactECharts data-testid="drawdown-comparison-chart" option={drawdownOption} style={{ height: 320 }} />
                  : <Empty description="暂无回撤曲线" />}
              </Col>
            </Row>
          </Card>

          <Card title="参数差异">
            <Table
              rowKey="key"
              pagination={false}
              dataSource={parameterRows}
              locale={{ emptyText: '参数完全一致' }}
              columns={[
                { title: '参数路径', dataIndex: 'path' },
                { title: '左侧值', dataIndex: 'left' },
                { title: '右侧值', dataIndex: 'right' }
              ]}
            />
          </Card>

          <Card title="运行环境差异">
            <Table
              rowKey="key"
              pagination={false}
              dataSource={environmentRows}
              locale={{ emptyText: '运行环境完全一致' }}
              columns={[
                { title: '字段', dataIndex: 'path' },
                { title: '左侧值', dataIndex: 'left' },
                { title: '右侧值', dataIndex: 'right' }
              ]}
            />
          </Card>
        </>
      )}
    </Space>
  );
}
