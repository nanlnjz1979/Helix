import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Col, Empty, Row, Space, Statistic, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

const issueTitles = {
  ACTIVE_CATEGORY_WITHOUT_POLICY: '有效类别缺少策略',
  DISABLED_CATEGORY_REMAINS: '存在已停用类别',
  OVERRIDE_EXPIRING_SOON: '临时权益例外即将到期',
  EXPIRED_CATEGORY_ASSIGNMENT: '类别分配已到期',
  USER_WITHOUT_ACTIVE_CATEGORY: '用户没有有效类别'
};

function issueTitle(code) {
  return issueTitles[code] || code;
}

function severityColor(severity) {
  return severity === 'critical' ? 'red' : severity === 'warning' ? 'orange' : 'blue';
}

export default function AdminEntitlementQuality() {
  const [state, setState] = useState({ loading: true, data: null, error: null });
  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      setState({ loading: false, data: await typedAdminClient.getEntitlementQuality(), error: null });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  if (state.loading && !state.data) return <div aria-live="polite">正在加载授权质量</div>;
  if (state.error?.response?.status === 403) {
    return <Alert type="error" showIcon message="没有授权质量权限" description="请联系系统管理员开通 ADMIN_ENTITLEMENT_QUALITY_READ 权限。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (state.error && !state.data) {
    return <Alert type="error" showIcon message="授权质量暂时不可用" description="授权质量服务未返回数据，请稍后重试。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!state.data) return <Empty description="暂无授权质量数据" />;

  const { categories = {}, assignments = {}, overrides = {}, issues = [] } = state.data;
  const columns = [
    { title: '级别', dataIndex: 'severity', key: 'severity', render: value => <Tag color={severityColor(value)}>{value}</Tag> },
    { title: '问题', dataIndex: 'code', key: 'code', render: value => issueTitle(value) },
    { title: '代码', dataIndex: 'code', key: 'codeValue' },
    { title: '数量', dataIndex: 'count', key: 'count' },
    { title: '说明', dataIndex: 'description', key: 'description' }
  ];

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div><Title level={3} style={{ margin: 0 }}>授权质量</Title><Text type="secondary">只读检查人员类别、分配和临时权益数据</Text></div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>
      <Row gutter={[16, 16]}>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="有效类别" value={categories.active ?? '--'} /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="草稿类别" value={categories.draft ?? '--'} /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="已停用类别" value={categories.disabled ?? '--'} /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card><Statistic title="有效类别缺少策略" value={categories.missingPolicy ?? '--'} /></Card></Col>
      </Row>
      <Row gutter={[16, 16]}>
        <Col xs={24} lg={12}><Card title="类别分配"><Space size="large"><Statistic title="有效分配" value={assignments.active ?? '--'} /><Statistic title="已到期" value={assignments.expired ?? '--'} /><Statistic title="无有效类别用户" value={assignments.usersWithoutActiveCategory ?? '--'} /></Space></Card></Col>
        <Col xs={24} lg={12}><Card title="临时权益例外"><Space size="large"><Statistic title="当前有效" value={overrides.active ?? '--'} /><Statistic title="未来 7 天到期" value={overrides.expiringNext7Days ?? '--'} /></Space></Card></Col>
      </Row>
      <Card title="需要关注的问题">
        <Table rowKey="code" size="small" pagination={false} dataSource={issues} columns={columns} locale={{ emptyText: '当前没有授权质量问题' }} />
      </Card>
    </Space>
  );
}
