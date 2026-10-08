import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Col, Descriptions, Empty, Row, Space, Statistic, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { FileSearchOutlined, ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

const statusColor = (status) => ({
  SUCCEEDED: 'green', ACTIVE: 'green', ELIGIBLE: 'orange', EXPIRED: 'red', ORPHANED: 'red',
  RUNNING: 'blue', FAILED: 'red'
}[status] || 'default');

const formatDate = (value) => value ? new Date(value).toLocaleString() : '--';
const formatBytes = (value) => {
  if (value === null || value === undefined) return '--';
  if (value < 1024) return `${value} B`;
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`;
  if (value < 1024 * 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(1)} MB`;
  return `${(value / (1024 * 1024 * 1024)).toFixed(1)} GB`;
};

function StatusTag({ value }) {
  return value ? <Tag color={statusColor(value)}>{value}</Tag> : <Text type="secondary">--</Text>;
}

export default function AdminLifecycle() {
  const [state, setState] = useState({ loading: true, data: null, error: null });
  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      setState({ loading: false, data: await typedAdminClient.getLifecycleOverview(), error: null });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  if (state.loading && !state.data) return <div aria-live="polite">正在加载生命周期状态</div>;
  if (state.error?.response?.status === 403) {
    return <Alert type="error" showIcon message="没有生命周期状态权限" description="请联系系统管理员开通 ADMIN_LIFECYCLE_READ 权限。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (state.error && !state.data) {
    return <Alert type="error" showIcon message="生命周期状态暂时不可用" description="生命周期投影服务未返回数据，请稍后重试。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!state.data) return <Empty description="暂无生命周期状态" />;

  const { policy, latestCleanupRun, summary = {}, recentArtifacts = [], alerts = [], owner } = state.data;
  const artifactColumns = [
    { title: '产物 ID', dataIndex: 'id', key: 'id' },
    { title: '类型', dataIndex: 'type', key: 'type' },
    { title: '状态', dataIndex: 'status', key: 'status', render: value => <StatusTag value={value} /> },
    { title: '过期时间', dataIndex: 'expiresAt', key: 'expiresAt', render: formatDate },
    { title: '大小', dataIndex: 'sizeBytes', key: 'sizeBytes', render: formatBytes },
    { title: '关联 Run', dataIndex: 'runId', key: 'runId', render: value => value || '--' },
    { title: '原因', dataIndex: 'reason', key: 'reason', render: value => value || '--' }
  ];
  const alertColumns = [
    { title: '级别', dataIndex: 'severity', key: 'severity', render: value => <StatusTag value={value} /> },
    { title: '告警', dataIndex: 'title', key: 'title' },
    { title: '说明', dataIndex: 'description', key: 'description' },
    { title: '建议', dataIndex: 'recommendedAction', key: 'recommendedAction' }
  ];

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div><Title level={3} style={{ margin: 0 }}>产物生命周期</Title><Text type="secondary">只读展示清理策略、产物状态和处置提示，不直接删除文件</Text></div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>

      <Row gutter={[16, 16]}>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="结果保留" value={policy?.resultRetentionDays ?? '--'} suffix="天" /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="日志保留" value={policy?.logRetentionDays ?? '--'} suffix="天" /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="报告保留" value={policy?.reportRetentionDays ?? '--'} suffix="天" /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="临时产物" value={policy?.tempRetentionHours ?? '--'} suffix="小时" /></Card></Col>
      </Row>

      <Card title="产物计数">
        <Space size="large" wrap>
          <Statistic title="活动中" value={summary.activeArtifacts ?? '--'} />
          <Statistic title="待清理" value={summary.eligibleArtifacts ?? '--'} />
          <Statistic title="已过期" value={summary.expiredArtifacts ?? '--'} />
          <Statistic title="孤儿产物" value={summary.orphanArtifacts ?? '--'} />
          <Statistic title="总大小" value={formatBytes(summary.totalBytes)} />
        </Space>
      </Card>

      <Card title="最近清理运行" extra={<FileSearchOutlined />}>
        {latestCleanupRun ? <Descriptions column={{ xs: 1, sm: 2, md: 3 }} bordered size="small">
          <Descriptions.Item label="运行 ID">{latestCleanupRun.id}</Descriptions.Item>
          <Descriptions.Item label="开始时间">{formatDate(latestCleanupRun.startedAt)}</Descriptions.Item>
          <Descriptions.Item label="完成时间">{formatDate(latestCleanupRun.completedAt)}</Descriptions.Item>
          <Descriptions.Item label="状态"><StatusTag value={latestCleanupRun.status} /></Descriptions.Item>
          <Descriptions.Item label="扫描">{latestCleanupRun.scannedCount}</Descriptions.Item>
          <Descriptions.Item label="已删除">{latestCleanupRun.deletedCount}</Descriptions.Item>
          <Descriptions.Item label="已跳过">{latestCleanupRun.skippedCount}</Descriptions.Item>
          <Descriptions.Item label="孤儿">{latestCleanupRun.orphanCount}</Descriptions.Item>
          {latestCleanupRun.message && <Descriptions.Item label="说明">{latestCleanupRun.message}</Descriptions.Item>}
        </Descriptions> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无清理运行记录" />}
      </Card>

      <Card title="最近产物"><Table rowKey="id" size="small" pagination={{ pageSize: 8 }} dataSource={recentArtifacts} columns={artifactColumns} locale={{ emptyText: '暂无产物记录' }} /></Card>
      <Card title="生命周期告警"><Table rowKey="code" size="small" pagination={false} dataSource={alerts} columns={alertColumns} locale={{ emptyText: '当前没有生命周期告警' }} /></Card>
      <Card title="负责人">{owner ? <Descriptions column={1} size="small"><Descriptions.Item label="团队">{owner.team}</Descriptions.Item><Descriptions.Item label="联系">{owner.contact || '--'}</Descriptions.Item></Descriptions> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无负责人信息" />}</Card>
    </Space>
  );
}
