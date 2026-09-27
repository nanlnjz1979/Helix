import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Descriptions, Drawer, Empty, Input, Select, Space, Spin, Table, Tag, Typography } from 'antd';
import { EyeOutlined, FileSearchOutlined, ReloadOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { typedTemplateClient } from '../services/typedHelixApi';

const riskLabels = { low: '低风险', medium: '中风险', high: '高风险' };
const statusLabels = { published: ['已发布', 'success'], offline: ['已下线', 'warning'] };

export default function AdminTemplates() {
  const navigate = useNavigate();
  const [items, setItems] = useState([]);
  const [selected, setSelected] = useState(null);
  const [search, setSearch] = useState('');
  const [riskLevel, setRiskLevel] = useState();
  const [state, setState] = useState({ loading: true, error: null });

  const load = useCallback(() => {
    setState({ loading: true, error: null });
    const query = { pageSize: 50 };
    if (search.trim()) query.q = search.trim();
    if (riskLevel) query.riskLevel = riskLevel;
    return typedTemplateClient.list(query).then((value) => {
      setItems(Array.isArray(value?.items) ? value.items : []);
      setState({ loading: false, error: null });
    }).catch((error) => {
      setItems([]);
      setState({ loading: false, error });
    });
  }, [riskLevel, search]);

  useEffect(() => { load(); }, [load]);

  const columns = [
    { title: '模板名称', dataIndex: 'name', key: 'name' },
    { title: '版本', dataIndex: 'version', key: 'version', render: (value) => `v${value}` },
    { title: '风险等级', dataIndex: 'riskLevel', key: 'riskLevel', render: (value) => <Tag color={value === 'high' ? 'error' : value === 'medium' ? 'warning' : 'success'}>{riskLabels[value] || value || '-'}</Tag> },
    { title: '运行环境', key: 'runtime', render: (_, item) => `${item.language || '-'} / ${item.sdkType || '-'}` },
    { title: '状态', dataIndex: 'status', key: 'status', render: (value) => { const [label, color] = statusLabels[value] || [value, 'default']; return <Tag color={color}>{label}</Tag>; } },
    { title: '操作', key: 'actions', render: (_, item) => <Button icon={<EyeOutlined />} onClick={() => setSelected(item)}>查看详情</Button> }
  ];

  const publishedCount = items.filter((item) => item.status === 'published').length;
  const offlineCount = items.filter((item) => item.status === 'offline').length;

  return <div>
    <Space style={{ width: '100%', justifyContent: 'space-between', marginBottom: 16 }}>
      <div><Typography.Title level={2} style={{ margin: 0 }}>模板管理</Typography.Title><Typography.Text type="secondary">管理已进入模板目录的公开版本。</Typography.Text></div>
      <Space><Button icon={<FileSearchOutlined />} onClick={() => navigate('/admin/templates/reviews')}>模板审核</Button><Button icon={<ReloadOutlined />} onClick={load}>刷新</Button></Space>
    </Space>
    {state.error && <Alert type="error" showIcon message="模板目录加载失败" description={state.error.message || '请稍后重试'} action={<Button onClick={load}>重试</Button>} style={{ marginBottom: 16 }} />}
    <Space wrap style={{ marginBottom: 16 }}>
      <Input.Search allowClear placeholder="搜索模板名称" onSearch={setSearch} style={{ width: 280 }} />
      <Select allowClear placeholder="风险等级" value={riskLevel} onChange={setRiskLevel} style={{ width: 140 }} options={[
        { value: 'low', label: '低风险' }, { value: 'medium', label: '中风险' }, { value: 'high', label: '高风险' }
      ]} />
    </Space>
    <Space size="large" style={{ marginBottom: 16 }}>
      <Typography.Text>目录总数：{items.length}</Typography.Text>
      <Typography.Text>已发布：{publishedCount}</Typography.Text>
      <Typography.Text>已下线：{offlineCount}</Typography.Text>
    </Space>
    <Card>{state.loading ? <div style={{ textAlign: 'center', padding: 40 }}><Spin /></div> : items.length === 0 ? <Empty description="暂无模板目录记录" /> : <Table rowKey="id" columns={columns} dataSource={items} pagination={false} />}</Card>
    <Drawer title={selected ? `模板详情：${selected.name}` : '模板详情'} width={560} open={Boolean(selected)} onClose={() => setSelected(null)}>
      {selected && <Descriptions bordered size="small" column={1}>
        <Descriptions.Item label="模板名称">{selected.name}</Descriptions.Item>
        <Descriptions.Item label="版本">v{selected.version}</Descriptions.Item>
        <Descriptions.Item label="状态">{statusLabels[selected.status]?.[0] || selected.status}</Descriptions.Item>
        <Descriptions.Item label="风险等级">{riskLabels[selected.riskLevel] || selected.riskLevel || '-'}</Descriptions.Item>
        <Descriptions.Item label="语言">{selected.language || '-'}</Descriptions.Item>
        <Descriptions.Item label="SDK">{selected.sdkType || '-'}（最低版本：{selected.minimumSdkVersion || '-'}）</Descriptions.Item>
        <Descriptions.Item label="代码摘要">{selected.codeHash || '-'}</Descriptions.Item>
      </Descriptions>}
    </Drawer>
  </div>;
}
