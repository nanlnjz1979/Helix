import React, { useCallback, useEffect, useState } from 'react';
import dayjs from 'dayjs';
import { Alert, Button, Card, DatePicker, Form, Input, Modal, Space, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';
import './AdminDatasets.css';

const labels = { registered: ['已登记', 'processing'], ready: ['可回测', 'success'], blocked: ['已阻断', 'error'], withdrawn: ['已撤回', 'warning'] };
const storageModeLabels = {
  immutable_table: ['不可变发布表', 'blue'],
  current_view: ['滚动视图', 'orange']
};
const tableDefaults = {
  // stock_daily is the raw daily bar table. stock_daily_vvv is a snapshot view and has no date column.
  noneTable: 'stock_daily',
  qfqTable: 'stock_daily_qfq_vv',
  hfqTable: 'stock_daily_hfq_vv'
};

function canonicalizeManifest(value) {
  if (Array.isArray(value)) return value.map(canonicalizeManifest);
  if (value && typeof value === 'object') {
    return Object.keys(value).sort().reduce((result, key) => {
      result[key] = canonicalizeManifest(value[key]);
      return result;
    }, {});
  }
  return value;
}

async function calculateManifestHash(manifest) {
  const cryptoApi = globalThis.crypto;
  if (!cryptoApi?.subtle || typeof TextEncoder === 'undefined') {
    throw new Error('当前浏览器不支持 Manifest Hash 计算，请升级浏览器');
  }
  const canonicalJson = JSON.stringify(canonicalizeManifest(manifest));
  const digest = await cryptoApi.subtle.digest('SHA-256', new TextEncoder().encode(canonicalJson));
  const hex = Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, '0')).join('');
  return `sha256:${hex}`;
}

function lifecycleTag(value) {
  const [label, color] = labels[value] || [value || '未知', 'default'];
  return <Tag color={color}>{label}</Tag>;
}

export default function AdminDatasets() {
  const [form] = Form.useForm();
  const [items, setItems] = useState([]);
  const [state, setState] = useState({ loading: true, error: null });
  const [registerOpen, setRegisterOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [action, setAction] = useState(null);
  const [actionReason, setActionReason] = useState('');
  const [actionError, setActionError] = useState(null);

  const load = useCallback(() => {
    setState({ loading: true, error: null });
    return typedAdminClient.listDatasets().then((response) => {
      setItems(Array.isArray(response?.items) ? response.items : []);
      setState({ loading: false, error: null });
    }).catch((error) => {
      setItems([]);
      setState({ loading: false, error });
    });
  }, []);

  useEffect(() => { load(); }, [load]);

  const register = async (values) => {
    setSubmitting(true);
    try {
      const {
        noneTable,
        qfqTable,
        hfqTable,
        ...requestValues
      } = values;
      const coverageStart = values.coverageStart?.format('YYYY-MM-DD');
      const coverageEnd = values.coverageEnd?.format('YYYY-MM-DD');
      const componentCoverage = {
        daily: {
          database: 'default',
          tables: { none: noneTable?.trim(), qfq: qfqTable?.trim(), hfq: hfqTable?.trim() }
        }
      };
      // ClickHouse and the fixed daily protocol are platform-owned; the form only defines tables and coverage.
      const generatedManifest = {
        datasetId: values.id?.trim(),
        releaseVersion: values.version?.trim(),
        sourceType: 'clickhouse',
        schemaVersion: 'v1',
        storageMode: 'immutable_table',
        coverage: { start: coverageStart, end: coverageEnd },
        components: componentCoverage
      };
      const manifestJson = generatedManifest;
      const manifestHash = await calculateManifestHash(manifestJson);
      await typedAdminClient.registerDataset({
        ...requestValues,
        manifestHash,
        sourceProvider: values.sourceProvider || 'stockdata',
        serviceStatus: values.serviceStatus || 'available',
        storageMode: 'immutable_table',
        adjustmentMode: 'none',
        qualityStatus: 'ready',
        schemaVersion: 'v1',
        componentCoverage,
        manifestJson,
        coverageStart,
        coverageEnd,
        latestCompleteTradingDate: coverageEnd,
        pointInTimeSupport: false
      });
      setRegisterOpen(false);
      form.resetFields();
      await load();
    } catch (error) {
      setActionError(error);
    } finally {
      setSubmitting(false);
    }
  };

  const runAction = async () => {
    if (!actionReason.trim()) return;
    setSubmitting(true);
    try {
      await typedAdminClient[`${action.operation}Dataset`](action.id, action.version, actionReason.trim());
      setAction(null);
      setActionReason('');
      setActionError(null);
      await load();
    } catch (error) {
      setActionError(error);
    } finally {
      setSubmitting(false);
    }
  };

  const openAction = (operation, item) => {
    setActionError(null);
    setAction({ operation, ...item });
  };

  const columns = [
    { title: '数据集 / 版本', key: 'identity', render: (_, item) => `${item.id} / ${item.version}` },
    { title: '类型', dataIndex: 'storageMode', key: 'storageMode', render: (value) => {
      const [label, color] = storageModeLabels[value] || storageModeLabels.immutable_table;
      return <Tag color={color}>{label}</Tag>;
    } },
    { title: '来源', dataIndex: 'sourceProvider', key: 'sourceProvider' },
    { title: '市场 / 频率', key: 'market', render: (_, item) => `${item.market || '-'} / ${item.frequency || '-'}` },
    { title: '覆盖范围', key: 'coverage', render: (_, item) => `${item.coverageStart} 至 ${item.coverageEnd}` },
    { title: '质量', dataIndex: 'qualityStatus', key: 'qualityStatus' },
    { title: '生命周期', dataIndex: 'lifecycleStatus', key: 'lifecycleStatus', render: lifecycleTag },
    { title: '操作', key: 'actions', render: (_, item) => <Space wrap>
      {item.lifecycleStatus === 'registered' && <Button aria-label="发布" type="primary" onClick={() => openAction('publish', item)}>发布</Button>}
      {item.lifecycleStatus !== 'blocked' && item.lifecycleStatus !== 'withdrawn' && <Button aria-label="阻断" onClick={() => openAction('block', item)}>阻断</Button>}
      {item.lifecycleStatus !== 'withdrawn' && <Button aria-label="撤回" danger onClick={() => openAction('withdraw', item)}>撤回</Button>}
    </Space> }
  ];

  return <div>
    <Space style={{ width: '100%', justifyContent: 'space-between', marginBottom: 16 }}>
      <div><Typography.Title level={2} style={{ margin: 0 }}>数据集管理</Typography.Title><Typography.Text type="secondary">登记 stockdata 已生成的版本，管理平台可用状态</Typography.Text></div>
      <Space><Button aria-label="登记版本" icon={<PlusOutlined />} type="primary" onClick={() => setRegisterOpen(true)}>登记版本</Button><Button aria-label="刷新" icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button></Space>
    </Space>
    <Alert type="info" showIcon message="仅登记 stockdata manifest" description="此页面不上传原始数据，也不直接写入 ClickHouse。" style={{ marginBottom: 16 }} />
    {state.error && <Alert type="error" showIcon message="数据集管理加载失败" description={state.error?.response?.data?.message || state.error.message || '请稍后重试'} action={<Button onClick={load}>重试</Button>} style={{ marginBottom: 16 }} />}
    <Card><Table loading={state.loading} rowKey={(item) => `${item.id}:${item.version}`} columns={columns} dataSource={items} pagination={false} locale={{ emptyText: '暂无登记的数据集版本' }} /></Card>
    <Modal className="admin-datasets-register-modal" width={820} title="登记数据集版本" open={registerOpen} onCancel={() => { setRegisterOpen(false); form.resetFields(); }} footer={null} destroyOnClose>
      <Form
        form={form}
        layout="vertical"
        onFinish={register}
        initialValues={{
          sourceProvider: 'stockdata',
          serviceStatus: 'available',
          qualityStatus: 'ready',
          ...tableDefaults
        }}
      >
        <div className="admin-dataset-core-grid">
          <Form.Item name="id" label="数据集 ID" rules={[{ required: true, message: '请输入数据集 ID' }]}><Input /></Form.Item>
          <Form.Item name="version" label="版本" rules={[{ required: true, message: '请输入版本' }]}><Input /></Form.Item>
          <Form.Item name="coverageStart" label="覆盖开始" rules={[{ required: true, message: '请选择开始日期' }]}>
            <DatePicker inputReadOnly format="YYYY-MM-DD" placeholder="请选择日期" />
          </Form.Item>
          <Form.Item
            name="coverageEnd"
            label="覆盖结束"
            dependencies={['coverageStart']}
            rules={[
              { required: true, message: '请选择结束日期' },
              ({ getFieldValue }) => ({
                validator(_, value) {
                  const start = getFieldValue('coverageStart');
                  if (!start || !value || !dayjs.isDayjs(start) || !dayjs.isDayjs(value) || !value.isBefore(start, 'day')) {
                    return Promise.resolve();
                  }
                  return Promise.reject(new Error('结束日期不能早于开始日期'));
                }
              })
            ]}
          >
            <DatePicker
              inputReadOnly
              format="YYYY-MM-DD"
              placeholder="请选择日期"
              disabledDate={(current) => {
                const start = form.getFieldValue('coverageStart');
                return Boolean(start && current && current.isBefore(start, 'day'));
              }}
            />
          </Form.Item>
        </div>
        <div className="admin-dataset-storage-panel">
          <Typography.Title level={5}>ClickHouse 日线表</Typography.Title>
          <Typography.Paragraph type="secondary">系统固定使用 default 数据库和日线协议字段；登记只需要提供三种复权表名。</Typography.Paragraph>
          <div className="admin-dataset-storage-grid">
            <Form.Item name="noneTable" label="不复权表名" rules={[{ required: true, message: '请输入不复权表名' }]}><Input /></Form.Item>
            <Form.Item name="qfqTable" label="前复权表名" rules={[{ required: true, message: '请输入前复权表名' }]}><Input /></Form.Item>
            <Form.Item name="hfqTable" label="后复权表名" rules={[{ required: true, message: '请输入后复权表名' }]}><Input /></Form.Item>
          </div>
        </div>
        {actionError && <Alert type="error" showIcon message="登记失败" description={actionError?.response?.data?.message || actionError.message} style={{ marginBottom: 16 }} />}
        <div className="admin-dataset-form-actions"><Button aria-label="登记" type="primary" htmlType="submit" loading={submitting}>登记</Button></div>
      </Form>
    </Modal>
    <Modal title={`${action?.operation === 'publish' ? '发布' : action?.operation === 'block' ? '阻断' : '撤回'}数据集版本`} open={Boolean(action)} onCancel={() => { setAction(null); setActionReason(''); setActionError(null); }} onOk={runAction} okText="确定" cancelText="取消" okButtonProps={{ 'aria-label': '确定', loading: submitting, disabled: !actionReason.trim() }} destroyOnClose>
      <Typography.Paragraph>{action ? `${action.id} / ${action.version}` : ''}</Typography.Paragraph>
      <Input.TextArea rows={4} value={actionReason} onChange={(event) => setActionReason(event.target.value)} placeholder="请输入操作原因" />
      {actionError && <Alert type="error" showIcon message="操作失败" description={actionError?.response?.data?.message || actionError.message} style={{ marginTop: 16 }} />}
    </Modal>
  </div>;
}
