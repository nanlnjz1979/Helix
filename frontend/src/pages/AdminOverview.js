import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Col, Empty, Row, Space, Statistic, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

function formatNumber(value) {
  return value === null || value === undefined ? '--' : value;
}

function serviceMetric(value) {
  return value === null || value === undefined ? '--' : value;
}

export default function AdminOverview() {
  const [state, setState] = useState({ loading: true, data: null, error: null });

  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      const data = await typedAdminClient.getOverview();
      setState({ loading: false, data, error: null });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  if (state.loading && !state.data) return <div aria-live="polite">正在加载运营总览</div>;
  if (state.error?.response?.status === 403) {
    return <Alert type="error" showIcon message="没有运营总览权限" description="请联系系统管理员开通 ADMIN_OVERVIEW_READ 权限。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (state.error && !state.data) {
    return <Alert type="error" showIcon message="运营总览暂时不可用" description="运营指标服务未返回数据，请稍后重试。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!state.data) return <Empty description="暂无运营数据" />;

  const { runs, outbox, settlement, quality, services = [] } = state.data;
  const serviceColumns = [
    { title: '服务', dataIndex: 'name', key: 'name' },
    { title: '状态', dataIndex: 'status', key: 'status', render: status => <Tag color={status === 'UP' ? 'green' : status === 'DOWN' ? 'red' : status === 'DISABLED' ? 'default' : 'gold'}>{status}</Tag> },
    { title: '说明', dataIndex: 'reason', key: 'reason', render: reason => reason || '--' },
    { title: '排队任务', dataIndex: 'queuedTasks', key: 'queuedTasks', render: serviceMetric },
    { title: '运行任务', dataIndex: 'runningTasks', key: 'runningTasks', render: serviceMetric },
    { title: '失败任务（24小时）', dataIndex: 'failedTasksLast24h', key: 'failedTasksLast24h', render: serviceMetric }
  ];
  const statusRows = Object.entries(runs.statusCounts || {}).map(([status, count]) => ({ key: status, status, count }));

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div><Title level={3} style={{ margin: 0 }}>运营总览</Title><Text type="secondary">只读指标与依赖状态</Text></div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>
      <Row gutter={[16, 16]}>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="回测总数" value={formatNumber(runs.total)} /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="队列等待" value={formatNumber(runs.queueWaiting)} /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="近 24 小时失败" value={formatNumber(runs.failedLast24h)} /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="近 24 小时超时" value={formatNumber(runs.timedOutLast24h)} /></Card></Col>
      </Row>
      <Row gutter={[16, 16]}>
        <Col xs={24} lg={12}><Card title="Outbox"><Space size="large"><Statistic title="待发布" value={formatNumber(outbox.pending)} /><Statistic title="失败" value={formatNumber(outbox.failed)} /></Space><div style={{ marginTop: 12 }}><Text type="secondary">最早待发布：{outbox.oldestPendingAt || '--'}</Text></div></Card></Col>
        <Col xs={24} lg={12}><Card title="积分与数据质量"><Space size="large"><Statistic title="冻结积分" value={formatNumber(settlement.heldPoints)} /><Statistic title="未对账运行" value={formatNumber(settlement.unreconciledRuns)} /><Statistic title="质量告警" value={formatNumber(quality.warningResultsLast24h)} /></Space></Card></Col>
      </Row>
      <Card title="运行状态分布"><Table size="small" pagination={false} dataSource={statusRows} columns={[{ title: '状态', dataIndex: 'status' }, { title: '数量', dataIndex: 'count' }]} locale={{ emptyText: '暂无运行数据' }} /></Card>
      <Card title="依赖服务状态"><Table rowKey="name" size="small" pagination={false} dataSource={services} columns={serviceColumns} locale={{ emptyText: '暂无服务状态' }} /></Card>
    </Space>
  );
}
