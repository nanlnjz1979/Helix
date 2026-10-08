import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Empty, Input, Space, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { ReloadOutlined, SearchOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

export default function AdminAuditLogs() {
  const [filters, setFilters] = useState({ action: '', resourceType: '' });
  const [appliedFilters, setAppliedFilters] = useState({ action: '', resourceType: '' });
  const [state, setState] = useState({ loading: true, data: null, error: null });

  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      setState({ loading: false, data: await typedAdminClient.getAuditLogs(appliedFilters), error: null });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, [appliedFilters]);

  useEffect(() => { load(); }, [load]);

  if (state.loading && !state.data) return <div aria-live="polite">正在加载审计日志</div>;
  if (state.error?.response?.status === 403) {
    return <Alert type="error" showIcon message="没有审计日志权限" description="请联系系统管理员开通 ADMIN_AUDIT_READ 权限。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (state.error && !state.data) {
    return <Alert type="error" showIcon message="审计日志暂时不可用" description="审计服务未返回数据，请稍后重试。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!state.data) return <Empty description="暂无审计数据" />;

  const columns = [
    { title: '时间', dataIndex: 'occurredAt', key: 'occurredAt' },
    { title: '操作者', dataIndex: 'actorId', key: 'actorId', render: value => value || '--' },
    { title: '动作', dataIndex: 'action', key: 'action' },
    { title: '资源', dataIndex: 'resourceType', key: 'resourceType', render: (value, record) => `${value}${record.resourceId ? ` / ${record.resourceId}` : ''}` },
    { title: '结果', dataIndex: 'outcome', key: 'outcome', render: value => <Tag color={value === 'SUCCESS' ? 'green' : value === 'DENIED' ? 'orange' : 'red'}>{value}</Tag> },
    { title: '理由', dataIndex: 'reason', key: 'reason', render: value => value || '--' },
    { title: '前摘要', dataIndex: 'beforeSummary', key: 'beforeSummary', render: value => value || '{}' },
    { title: '后摘要', dataIndex: 'afterSummary', key: 'afterSummary', render: value => value || '{}' }
  ];

  const submitFilters = () => setAppliedFilters({ ...filters });

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div><Title level={3} style={{ margin: 0 }}>审计日志</Title><Text type="secondary">只读记录操作者、资源、理由、前后摘要和结果</Text></div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>
      <Card>
        <Space wrap>
          <label htmlFor="audit-action">动作</label>
          <Input id="audit-action" aria-label="动作" placeholder="例如 POINTS_ADJUST" value={filters.action} onChange={event => setFilters(previous => ({ ...previous, action: event.target.value }))} />
          <label htmlFor="audit-resource">资源类型</label>
          <Input id="audit-resource" aria-label="资源类型" placeholder="例如 points_account" value={filters.resourceType} onChange={event => setFilters(previous => ({ ...previous, resourceType: event.target.value }))} />
          <Button type="primary" icon={<SearchOutlined />} onClick={submitFilters}>筛选</Button>
        </Space>
      </Card>
      <Card title={`记录（${state.data.total ?? state.data.items?.length ?? 0}）`}>
        <Table rowKey="id" size="small" scroll={{ x: 1100 }} pagination={false} dataSource={state.data.items || []} columns={columns} locale={{ emptyText: '当前没有审计记录' }} />
      </Card>
    </Space>
  );
}
