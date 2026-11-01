import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Descriptions, Drawer, Space, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { EyeOutlined, ReloadOutlined } from '@ant-design/icons';
import { typedDatasetClient } from '../services/typedHelixApi';

const qualityLabels = { ready: ['可用', 'success'], warning: ['有告警', 'warning'], blocked: ['不可用', 'error'] };

function statusTag(value) {
  const [label, color] = qualityLabels[value] || [value || '未知', 'default'];
  return <Tag color={color}>{label}</Tag>;
}

export default function DataCenter() {
  const [items, setItems] = useState([]);
  const [selected, setSelected] = useState(null);
  const [quality, setQuality] = useState(null);
  const [state, setState] = useState({ loading: true, error: null });
  const [qualityState, setQualityState] = useState({ loading: false, error: null });

  const load = useCallback(() => {
    setState({ loading: true, error: null });
    return typedDatasetClient.listReady().then((response) => {
      setItems(Array.isArray(response?.items) ? response.items : []);
      setState({ loading: false, error: null });
    }).catch((error) => {
      setItems([]);
      setState({ loading: false, error });
    });
  }, []);

  useEffect(() => { load(); }, [load]);

  const openQuality = (item) => {
    setSelected(item);
    setQuality(null);
    setQualityState({ loading: true, error: null });
    typedDatasetClient.getQuality(item.id, item.version).then((value) => {
      setQuality(value);
      setQualityState({ loading: false, error: null });
    }).catch((error) => setQualityState({ loading: false, error }));
  };

  const columns = [
    { title: '数据集', dataIndex: 'id', key: 'id' },
    { title: '版本', dataIndex: 'version', key: 'version' },
    { title: '复权方式', dataIndex: 'adjustmentMode', key: 'adjustmentMode', render: (value) => value || '--' },
    { title: '覆盖范围', key: 'coverage', render: (_, item) => `${item.coverageStart || '--'} 至 ${item.coverageEnd || '--'}` },
    { title: '最新完整交易日', dataIndex: 'latestCompleteTradingDate', key: 'latestCompleteTradingDate', render: (value) => value || '-' },
    { title: '历史时点', key: 'pointInTime', render: (_, item) => item.pointInTime?.daily === true || item.pointInTimeSupport ? '支持' : '不保证' },
    { title: '质量状态', dataIndex: 'qualityStatus', key: 'qualityStatus', render: statusTag },
    { title: '操作', key: 'actions', render: (_, item) => <Button aria-label="查看质量" icon={<EyeOutlined />} onClick={() => openQuality(item)}>查看质量</Button> }
  ];

  return <Space direction="vertical" size="large" style={{ width: '100%' }}>
    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
      <div><Typography.Title level={3} style={{ margin: 0 }}>数据中心</Typography.Title><Typography.Text type="secondary">查看当前账号已授权的数据集版本和质量状态</Typography.Text></div>
      <Button aria-label="刷新" icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
    </div>
    {state.error && <Alert type="error" showIcon message="数据集目录加载失败" description={state.error?.response?.data?.message || state.error.message || '请稍后重试'} action={<Button aria-label="重试" onClick={load}>重试</Button>} />}
    {!state.error && !state.loading && items.length === 0 && <Alert type="info" showIcon message="暂无可用数据集" description="当前账号没有可用于回测的 ready 数据集版本。" />}
    <Card><Table loading={state.loading} rowKey={(item) => `${item.id}:${item.version}`} columns={columns} dataSource={items} pagination={false} locale={{ emptyText: '暂无授权数据集' }} /></Card>
    <Drawer title={selected ? `数据质量：${selected.id} / ${selected.version}` : '数据质量'} width={560} open={Boolean(selected)} onClose={() => setSelected(null)}>
      {qualityState.loading && <div aria-live="polite">正在加载质量详情</div>}
      {qualityState.error && <Alert type="error" showIcon message="质量详情加载失败" description={qualityState.error?.response?.data?.message || qualityState.error.message || '请稍后重试'} />}
    {quality && <Descriptions bordered size="small" column={1}>
        <Descriptions.Item label="数据集">{quality.datasetId}</Descriptions.Item>
        <Descriptions.Item label="版本">{quality.version}</Descriptions.Item>
        <Descriptions.Item label="质量状态">{statusTag(quality.qualityStatus)}</Descriptions.Item>
        <Descriptions.Item label="复权方式">{quality.adjustmentMode || '-'}</Descriptions.Item>
        <Descriptions.Item label="覆盖范围">{quality.coverageStart || '--'} 至 {quality.coverageEnd || '--'}</Descriptions.Item>
        <Descriptions.Item label="最新完整交易日">{quality.latestCompleteTradingDate || '-'}</Descriptions.Item>
        <Descriptions.Item label="公共回测结束日">{quality.commonBacktestEnd || '-'}</Descriptions.Item>
        <Descriptions.Item label="历史时点">{quality.pointInTime?.daily === true ? '支持' : '不保证'}</Descriptions.Item>
        <Descriptions.Item label="Manifest Hash">{quality.manifestHash}</Descriptions.Item>
        <Descriptions.Item label="质量问题">{quality.issues?.length ? `${quality.issues.length} 项` : '暂无结构化质量问题'}</Descriptions.Item>
      </Descriptions>}
    </Drawer>
  </Space>;
}
