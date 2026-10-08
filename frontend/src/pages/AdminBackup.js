import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Col, Descriptions, Empty, Row, Space, Statistic, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { DatabaseOutlined, ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

const statusColor = (status) => ({
  SUCCEEDED: 'green', VERIFIED: 'green', HEALTHY: 'green', PASSED: 'green',
  RUNNING: 'blue', PENDING: 'gold', DEGRADED: 'orange', FAILED: 'red', UNKNOWN: 'default'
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

export default function AdminBackup() {
  const [state, setState] = useState({ loading: true, data: null, error: null });
  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      setState({ loading: false, data: await typedAdminClient.getBackupOverview(), error: null });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  if (state.loading && !state.data) return <div aria-live="polite">正在加载备份状态</div>;
  if (state.error?.response?.status === 403) {
    return <Alert type="error" showIcon message="没有备份状态权限" description="请联系系统管理员开通 ADMIN_BACKUP_READ 权限。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (state.error && !state.data) {
    return <Alert type="error" showIcon message="备份状态暂时不可用" description="备份投影服务未返回数据，请稍后重试。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!state.data) return <Empty description="暂无备份状态" />;

  const { policy, latestBackup, recentBackups = [], storage, latestRecoveryDrill, alerts = [], owner } = state.data;
  const columns = [
    { title: '备份 ID', dataIndex: 'id', key: 'id' },
    { title: '完成时间', dataIndex: 'completedAt', key: 'completedAt', render: formatDate },
    { title: '状态', dataIndex: 'status', key: 'status', render: value => <StatusTag value={value} /> },
    { title: '校验', dataIndex: 'checksumStatus', key: 'checksumStatus', render: value => <StatusTag value={value} /> },
    { title: '大小', dataIndex: 'sizeBytes', key: 'sizeBytes', render: formatBytes },
    { title: '存储', dataIndex: 'storage', key: 'storage' }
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
        <div>
          <Title level={3} style={{ margin: 0 }}>数据备份与恢复</Title>
          <Text type="secondary">只读展示备份、存储和恢复演练状态，不直接执行高风险操作</Text>
        </div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>

      <Row gutter={[16, 16]}>
        <Col xs={24} sm={8}><Card><Statistic title="RPO" value={policy?.rpoMinutes ?? '--'} suffix="分钟" /></Card></Col>
        <Col xs={24} sm={8}><Card><Statistic title="RTO" value={policy?.rtoMinutes ?? '--'} suffix="分钟" /></Card></Col>
        <Col xs={24} sm={8}><Card><Statistic title="保留期" value={policy?.retentionDays ?? '--'} suffix="天" /></Card></Col>
      </Row>

      <Card title="最近备份" extra={<DatabaseOutlined />}>
        {latestBackup ? (
          <Descriptions column={{ xs: 1, sm: 2, md: 3 }} bordered size="small">
            <Descriptions.Item label="备份 ID">{latestBackup.id}</Descriptions.Item>
            <Descriptions.Item label="完成时间">{formatDate(latestBackup.completedAt)}</Descriptions.Item>
            <Descriptions.Item label="状态"><StatusTag value={latestBackup.status} /></Descriptions.Item>
            <Descriptions.Item label="校验"><StatusTag value={latestBackup.checksumStatus} /></Descriptions.Item>
            <Descriptions.Item label="大小">{formatBytes(latestBackup.sizeBytes)}</Descriptions.Item>
            <Descriptions.Item label="存储">{latestBackup.storage || '--'}</Descriptions.Item>
          </Descriptions>
        ) : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无备份记录" />}
      </Card>

      <Card title="备份历史">
        <Table rowKey="id" size="small" pagination={{ pageSize: 8 }} dataSource={recentBackups} columns={columns} locale={{ emptyText: '暂无备份记录' }} />
      </Card>

      <Row gutter={[16, 16]}>
        <Col xs={24} md={12}>
          <Card title="存储检查">
            {storage ? <Descriptions column={1} size="small">
              <Descriptions.Item label="状态"><StatusTag value={storage.status} /></Descriptions.Item>
              <Descriptions.Item label="检查时间">{formatDate(storage.lastCheckedAt)}</Descriptions.Item>
              <Descriptions.Item label="已用空间">{formatBytes(storage.usedBytes)}</Descriptions.Item>
              <Descriptions.Item label="可用空间">{formatBytes(storage.availableBytes)}</Descriptions.Item>
              {storage.message && <Descriptions.Item label="说明">{storage.message}</Descriptions.Item>}
            </Descriptions> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无存储检查" />}
          </Card>
        </Col>
        <Col xs={24} md={12}>
          <Card title="最近恢复演练">
            {latestRecoveryDrill ? <Descriptions column={1} size="small">
              <Descriptions.Item label="演练 ID">{latestRecoveryDrill.id}</Descriptions.Item>
              <Descriptions.Item label="完成时间">{formatDate(latestRecoveryDrill.completedAt)}</Descriptions.Item>
              <Descriptions.Item label="状态"><StatusTag value={latestRecoveryDrill.status} /></Descriptions.Item>
              <Descriptions.Item label="实际 RTO">{latestRecoveryDrill.rtoMinutes ?? '--'} 分钟</Descriptions.Item>
              {latestRecoveryDrill.message && <Descriptions.Item label="说明">{latestRecoveryDrill.message}</Descriptions.Item>}
            </Descriptions> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无恢复演练" />}
          </Card>
        </Col>
      </Row>

      <Card title="备份告警"><Table rowKey="code" size="small" pagination={false} dataSource={alerts} columns={alertColumns} locale={{ emptyText: '当前没有备份告警' }} /></Card>
      <Card title="负责人">{owner ? <Descriptions column={1} size="small"><Descriptions.Item label="团队">{owner.team}</Descriptions.Item><Descriptions.Item label="联系">{owner.contact || '--'}</Descriptions.Item></Descriptions> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无负责人信息" />}</Card>
    </Space>
  );
}
