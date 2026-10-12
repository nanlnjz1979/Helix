import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Descriptions, Empty, Space, Statistic, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { FileSearchOutlined, ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';
import { readPermissions } from '../utils/permissions';
import PolicyEditor from '../components/PolicyEditor';

const { Title, Text } = Typography;

// 产物生命周期策略的可编辑字段；ownerContact 允许留空。
const LIFECYCLE_POLICY_FIELDS = [
  { name: 'resultRetentionDays', label: '结果保留', suffix: '天', required: true, help: '回测结果产物超过这个天数会被清理。' },
  { name: 'logRetentionDays', label: '日志保留', suffix: '天', required: true },
  { name: 'reportRetentionDays', label: '报告保留', suffix: '天', required: true },
  { name: 'tempRetentionHours', label: '临时产物保留', suffix: '小时', required: true },
  { name: 'ownerTeam', label: '负责人团队', type: 'text', max: 120, required: true },
  { name: 'ownerContact', label: '联系方式', type: 'text', max: 240, placeholder: '邮箱 / 群 / 电话均可' }
];

// 模块级常量：PolicyEditor 把 load 放进了 useCallback 依赖，必须是稳定引用，
// 否则每次渲染都会重新拉取策略，形成死循环。
const loadLifecyclePolicy = () => typedAdminClient.getLifecyclePolicy();
const saveLifecyclePolicy = (values) => typedAdminClient.saveLifecyclePolicy(values);
const applyLifecyclePolicyVersion = (versionId, reason) => typedAdminClient.applyLifecyclePolicyVersion(versionId, reason);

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
  const permissions = useMemo(readPermissions, []);
  const canManagePolicy = permissions.has('ADMIN_LIFECYCLE_POLICY_MANAGE');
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

  const { latestCleanupRun, summary = {}, recentArtifacts = [], alerts = [] } = state.data;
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
        <div><Title level={3} style={{ margin: 0 }}>产物生命周期</Title><Text type="secondary">保留期可在此调整；页面只展示与处置，不直接删除文件</Text></div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>

      {/* 四个保留期不再单独铺只读卡——它们已经是下面「生命周期策略」里的可编辑字段。 */}
      <PolicyEditor
        title="生命周期策略"
        hint="这些保留期会真的驱动产物清理，不只是展示值。"
        fields={LIFECYCLE_POLICY_FIELDS}
        load={loadLifecyclePolicy}
        save={saveLifecyclePolicy}
        applyVersion={applyLifecyclePolicyVersion}
        canManage={canManagePolicy}
        onSaved={load}
      />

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
    </Space>
  );
}
