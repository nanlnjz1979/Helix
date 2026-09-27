import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Empty, Space, Spin, Table, Tag, Typography, message } from 'antd';
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { typedMyTemplateClient } from '../services/typedHelixApi';

const statusLabels = {
  draft: ['草稿', 'default'], reviewing: ['审核中', 'processing'], published: ['已发布', 'success'],
  rejected: ['已驳回，发布费已退回', 'error'], offline: ['已下线', 'warning']
};

export default function MyTemplates() {
  const navigate = useNavigate();
  const [items, setItems] = useState([]);
  const [state, setState] = useState({ loading: true, error: null });

  const load = useCallback(() => {
    setState({ loading: true, error: null });
    return typedMyTemplateClient.list().then((value) => {
      setItems(Array.isArray(value) ? value : []);
      setState({ loading: false, error: null });
    }).catch((error) => {
      setItems([]);
      setState({ loading: false, error });
    });
  }, []);

  useEffect(() => { load(); }, [load]);

  const columns = [
    { title: '模板名称', dataIndex: 'name', key: 'name' },
    { title: '版本', dataIndex: 'versionNo', key: 'versionNo', render: (value) => `v${value}` },
    { title: '状态', dataIndex: 'status', key: 'status', render: (value) => {
      const [label, color] = statusLabels[value] || [value, 'default'];
      return <Tag color={color}>{label}</Tag>;
    } },
    { title: '发布费', dataIndex: 'publishFeePoints', key: 'publishFeePoints', render: (value) => `${value || 0} 积分` },
    { title: '克隆价格', dataIndex: 'clonePricePoints', key: 'clonePricePoints', render: (value) => `${value || 0} 积分` },
    { title: '标签', dataIndex: 'tags', key: 'tags', render: (values) => (values || []).map((tag) => <Tag key={tag}>{tag}</Tag>) },
    { title: '审核说明', dataIndex: 'rejectionReason', key: 'rejectionReason', render: (value) => value || '-' },
    { title: '操作', key: 'actions', render: (_, item) => item.status === 'rejected' ? <Button
      type="link"
      onClick={() => navigate(`/my-templates/new?templateId=${encodeURIComponent(item.templateId)}&name=${encodeURIComponent(item.name)}`)}
    >创建新版本</Button> : null }
  ];

  return <div>
    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16 }}>
      <div><Typography.Title level={2} style={{ margin: 0 }}>我的模板</Typography.Title><Typography.Text type="secondary">个人模板需要管理员审核后进入模板库。</Typography.Text></div>
      <Space><Button icon={<ReloadOutlined />} onClick={load}>刷新</Button><Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/my-templates/new')}>发布模板</Button></Space>
    </div>
    {state.error && <Alert type="error" showIcon message="我的模板加载失败" description={state.error.message || '请稍后重试'} action={<Button onClick={load}>重试</Button>} style={{ marginBottom: 16 }} />}
    <Card>
      {state.loading ? <div style={{ textAlign: 'center', padding: 40 }}><Spin /></div> : items.length === 0 ? <Empty description="还没有模板，先发布一个策略模板" /> : <Table rowKey="templateVersionId" columns={columns} dataSource={items} pagination={false} />}
    </Card>
  </div>;
}
