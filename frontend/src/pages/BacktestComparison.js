import React, { useMemo, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Col,
  Empty,
  Input,
  Row,
  Space,
  Statistic,
  Table,
  Typography
} from 'antd';
import { ArrowLeftOutlined, ReloadOutlined } from '@ant-design/icons';
import ReactECharts from 'echarts-for-react';
import { useNavigate } from 'react-router-dom';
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

function errorMessage(error) {
  return error?.response?.data?.message
    || error?.response?.data?.errorCode
    || error?.message
    || '比较失败，请稍后重试';
}

function diffRows(diff) {
  return Object.entries(diff || {}).map(([path, values]) => ({
    key: path,
    path,
    left: values?.left ?? '--',
    right: values?.right ?? '--'
  }));
}

function curveOption(series, title, valueFormatter) {
  const points = Array.isArray(series) ? series : [];
  const dates = points.map((point) => point.date).filter(Boolean);
  return {
    title: { text: title, left: 'center', textStyle: { fontSize: 14 } },
    tooltip: { trigger: 'axis', valueFormatter },
    legend: { data: ['左侧回测', '右侧回测'], bottom: 0 },
    grid: { left: 48, right: 24, top: 48, bottom: 48 },
    xAxis: { type: 'category', data: dates },
    yAxis: { type: 'value', scale: true },
    series: [
      { name: '左侧回测', type: 'line', showSymbol: false, data: points.map((point) => point.left ?? null) },
      { name: '右侧回测', type: 'line', showSymbol: false, data: points.map((point) => point.right ?? null) }
    ]
  };
}

export default function BacktestComparison() {
  const navigate = useNavigate();
  const [leftRunId, setLeftRunId] = useState('');
  const [rightRunId, setRightRunId] = useState('');
  const [comparison, setComparison] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const submit = async () => {
    const left = leftRunId.trim();
    const right = rightRunId.trim();
    if (!left || !right || left === right) {
      setError('请输入两个不同的回测 ID');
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
  const equityOption = useMemo(
    () => curveOption(comparison?.series?.equityCurve, '净值曲线', (value) => Number(value).toFixed(4)),
    [comparison]
  );
  const drawdownOption = useMemo(
    () => curveOption(comparison?.series?.drawdownCurve, '回撤曲线', (value) => percentOrDash(value)),
    [comparison]
  );

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Space>
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/backtest')}>返回回测</Button>
        <Title level={3} style={{ margin: 0 }}>回测比较</Title>
      </Space>

      <Card title="选择回测">
        <Space wrap align="end">
          <div>
            <label htmlFor="left-run-id">左侧回测 ID</label>
            <Input
              id="left-run-id"
              aria-label="左侧回测 ID"
              placeholder="例如 bt_left"
              value={leftRunId}
              onChange={(event) => setLeftRunId(event.target.value)}
              style={{ display: 'block', width: 220 }}
            />
          </div>
          <div>
            <label htmlFor="right-run-id">右侧回测 ID</label>
            <Input
              id="right-run-id"
              aria-label="右侧回测 ID"
              placeholder="例如 bt_right"
              value={rightRunId}
              onChange={(event) => setRightRunId(event.target.value)}
              style={{ display: 'block', width: 220 }}
            />
          </div>
          <Button type="primary" onClick={submit} loading={loading}>开始比较</Button>
        </Space>
        <Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
          仅支持同一用户拥有且已完成结果持久化的回测；比较不会返回全量交易数据。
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
        <Card><Empty description="输入两个回测 ID 开始比较" /></Card>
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
                </ul>
              )}
            />
          )}

          <Card title="核心指标对照">
            <Row gutter={[16, 16]}>
              <Col xs={24} md={12}>
                <Card size="small" title={<span>左侧回测：<code>{comparison.left?.runId}</code></span>}>
                  <Row gutter={[12, 12]}>
                    <Col span={12}><Statistic title="收益率" value={percentOrDash(comparison.left?.summary?.totalReturn)} /></Col>
                    <Col span={12}><Statistic title="最大回撤" value={percentOrDash(comparison.left?.summary?.maxDrawdown)} /></Col>
                  </Row>
                </Card>
              </Col>
              <Col xs={24} md={12}>
                <Card size="small" title={<span>右侧回测：<code>{comparison.right?.runId}</code></span>}>
                  <Row gutter={[12, 12]}>
                    <Col span={12}><Statistic title="收益率" value={percentOrDash(comparison.right?.summary?.totalReturn)} /></Col>
                    <Col span={12}><Statistic title="最大回撤" value={percentOrDash(comparison.right?.summary?.maxDrawdown)} /></Col>
                  </Row>
                </Card>
              </Col>
            </Row>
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
