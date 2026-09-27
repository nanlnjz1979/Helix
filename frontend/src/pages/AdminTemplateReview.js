import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Descriptions, Drawer, Empty, Input, Modal, Space, Spin, Table, Tag, Typography, message } from 'antd';
import { EyeOutlined, ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

export default function AdminTemplateReview() {
  const [items, setItems] = useState([]);
  const [state, setState] = useState({ loading: true, error: null });
  const [rejecting, setRejecting] = useState(null);
  const [selected, setSelected] = useState(null);
  const [reason, setReason] = useState('');
  const load = useCallback(() => {
    setState({ loading: true, error: null });
    return typedAdminClient.listTemplateReviews().then((value) => {
      setItems(Array.isArray(value) ? value : []);
      setState({ loading: false, error: null });
    }).catch((error) => setState({ loading: false, error }));
  }, []);
  useEffect(() => { load(); }, [load]);

  const approve = async (item) => {
    try {
      await typedAdminClient.approveTemplate(item.templateId, item.templateVersionId);
      message.success('模板审核通过，发布费已结算');
      load();
    } catch (error) { message.error(error.message || '审核通过失败'); }
  };
  const reject = async () => {
    if (!reason.trim() || !rejecting) return;
    try {
      await typedAdminClient.rejectTemplate(rejecting.templateId, rejecting.templateVersionId, reason.trim());
      message.success('模板已驳回，发布费已退回');
      setRejecting(null); setReason(''); load();
    } catch (error) { message.error(error.message || '模板驳回失败'); }
  };
  const formatJson = (value) => JSON.stringify(value || {}, null, 2);
  const riskLabels = { low: '低风险', medium: '中风险', high: '高风险' };
  const columns = [
    { title: '模板', dataIndex: 'name', key: 'name' },
    { title: '作者', dataIndex: 'authorId', key: 'authorId' },
    { title: '版本', dataIndex: 'versionNo', key: 'versionNo', render: (value) => `v${value}` },
    { title: '发布费', dataIndex: 'publishFeePoints', key: 'publishFeePoints', render: (value) => `${value} 积分` },
    { title: '状态', dataIndex: 'status', key: 'status', render: (value) => <Tag color="processing">{value}</Tag> },
    { title: '操作', key: 'action', render: (_, item) => <Space>
      <Button icon={<EyeOutlined />} onClick={() => setSelected(item)}>查看内容</Button>
      <Button type="primary" onClick={() => approve(item)}>通过</Button>
      <Button danger onClick={() => setRejecting(item)}>驳回</Button>
    </Space> }
  ];
  return <div>
    <Space style={{ width: '100%', justifyContent: 'space-between', marginBottom: 16 }}><Typography.Title level={2} style={{ margin: 0 }}>模板审核</Typography.Title><Button icon={<ReloadOutlined />} onClick={load}>刷新</Button></Space>
    {state.error && <Alert type="error" showIcon message="审核队列加载失败" description={state.error.message || '请稍后重试'} action={<Button onClick={load}>重试</Button>} style={{ marginBottom: 16 }} />}
    <Card>{state.loading ? <div style={{ textAlign: 'center', padding: 40 }}><Spin /></div> : items.length === 0 ? <Empty description="暂无待审核模板" /> : <Table rowKey="templateVersionId" columns={columns} dataSource={items} pagination={false} />}</Card>
    <Drawer title={selected ? `审核内容：${selected.name} v${selected.versionNo}` : '审核内容'} width={760} open={Boolean(selected)} onClose={() => setSelected(null)}>
      {selected && <Space direction="vertical" size="middle" style={{ width: '100%' }}>
        <Descriptions bordered size="small" column={2}>
          <Descriptions.Item label="模板名称">{selected.name}</Descriptions.Item>
          <Descriptions.Item label="作者">{selected.authorId}</Descriptions.Item>
          <Descriptions.Item label="模板类型">{selected.typeName || selected.typeId || '-'}</Descriptions.Item>
          <Descriptions.Item label="风险等级">{riskLabels[selected.riskLevel] || selected.riskLevel || '-'}</Descriptions.Item>
          <Descriptions.Item label="语言">{selected.language || '-'}</Descriptions.Item>
          <Descriptions.Item label="SDK">{selected.sdkType || '-'} {selected.minimumSdkVersion ? `（最低 ${selected.minimumSdkVersion}）` : ''}</Descriptions.Item>
          <Descriptions.Item label="克隆价格">{selected.clonePricePoints || 0} 积分</Descriptions.Item>
          <Descriptions.Item label="标签">{(selected.tags || []).join('、') || '-'}</Descriptions.Item>
          <Descriptions.Item label="说明" span={2}>{selected.description || '-'}</Descriptions.Item>
          <Descriptions.Item label="风险提示" span={2}>{selected.riskNotice || '-'}</Descriptions.Item>
          <Descriptions.Item label="数据要求" span={2}>{selected.dataRequirements || '-'}</Descriptions.Item>
        </Descriptions>
        <div><Typography.Title level={5}>策略代码</Typography.Title><pre style={{ maxHeight: 360, overflow: 'auto', padding: 12, margin: 0, background: '#f6f8fa', whiteSpace: 'pre-wrap' }}>{selected.code || '未提交代码'}</pre></div>
        <div><Typography.Title level={5}>参数 Schema</Typography.Title><pre style={{ maxHeight: 240, overflow: 'auto', padding: 12, margin: 0, background: '#f6f8fa' }}>{formatJson(selected.parameterSchema)}</pre></div>
        {selected.qwesdkReportSummary && Object.keys(selected.qwesdkReportSummary).length > 0 && <div><Typography.Title level={5}>SDK 检查摘要</Typography.Title><pre style={{ maxHeight: 180, overflow: 'auto', padding: 12, margin: 0, background: '#f6f8fa' }}>{formatJson(selected.qwesdkReportSummary)}</pre></div>}
      </Space>}
    </Drawer>
    <Modal open={Boolean(rejecting)} title="驳回模板" okText="确认驳回并退回发布费" cancelText="取消" onOk={reject} onCancel={() => { setRejecting(null); setReason(''); }}><Input.TextArea rows={4} value={reason} onChange={(event) => setReason(event.target.value)} placeholder="请输入驳回原因" /></Modal>
  </div>;
}
