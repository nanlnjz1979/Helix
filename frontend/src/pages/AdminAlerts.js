import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Empty, Space, Statistic, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

// 与上方计数卡（严重/警告/提示）用同一套中文，避免同页两套词
const SEVERITY_LABELS = { critical: '严重', warning: '警告', info: '提示' };
const SEVERITY_COLORS = { critical: 'red', warning: 'orange', info: 'blue' };

export default function AdminAlerts() {
  const [state, setState] = useState({ loading: true, data: null, error: null });
  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      setState({ loading: false, data: await typedAdminClient.getAlerts(), error: null });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  if (state.loading && !state.data) return <div aria-live="polite">正在加载运营告警</div>;
  if (state.error?.response?.status === 403) {
    return <Alert type="error" showIcon message="没有运营告警权限" description="请联系系统管理员开通 ADMIN_ALERTS_READ 权限。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (state.error && !state.data) {
    return <Alert type="error" showIcon message="运营告警暂时不可用" description="告警服务未返回数据，请稍后重试。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!state.data) return <Empty description="暂无告警数据" />;

  const { summary, alerts = [] } = state.data;
  const columns = [
    { title: '级别', dataIndex: 'severity', key: 'severity', render: value => <Tag color={SEVERITY_COLORS[value] || 'default'}>{SEVERITY_LABELS[value] || value}</Tag> },
    { title: '告警', dataIndex: 'title', key: 'title' },
    { title: '说明', dataIndex: 'description', key: 'description' },
    { title: '来源', dataIndex: 'source', key: 'source' },
    { title: '建议', dataIndex: 'recommendedAction', key: 'recommendedAction' }
  ];

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div><Title level={3} style={{ margin: 0 }}>运营告警</Title><Text type="secondary">只读告警与处置提示，不提供高风险操作</Text></div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>
      <Space size="large">
        <Card><Statistic title="严重" value={summary.critical} /></Card>
        <Card><Statistic title="警告" value={summary.warning} /></Card>
        <Card><Statistic title="提示" value={summary.info} /></Card>
      </Space>
      <Card title="当前告警"><Table rowKey="code" size="small" pagination={false} dataSource={alerts} columns={columns} locale={{ emptyText: '当前没有告警' }} /></Card>
    </Space>
  );
}
