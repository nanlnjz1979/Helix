import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Button, Card, Descriptions, Drawer, Empty, Input, Select, Space, Tag, TreeSelect, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { EyeOutlined, ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';
import { buildCategoryTree } from '../utils/categoryTree';
import './AdminStrategies.css';

const { Title, Text } = Typography;

// 策略状态中文化（strategies.status 只有 draft/active/archived）。
const STATUS_META = {
  draft: { label: '草稿', color: 'default' },
  active: { label: '启用', color: 'green' },
  archived: { label: '已归档', color: 'orange' }
};

const statusTag = (status) => {
  const meta = STATUS_META[status] || { label: status || '--', color: 'default' };
  return <Tag color={meta.color}>{meta.label}</Tag>;
};

const formatDate = (value) => (value ? new Date(value).toLocaleString() : '--');

// 收益率/回撤：null 显示 --，否则百分比两位小数，涨跌着色。
const formatPercent = (value) => (value === null || value === undefined ? '--' : `${(value * 100).toFixed(2)}%`);
const percentTone = (value) => {
  if (value === null || value === undefined) return undefined;
  // 方向色：正收益红、负收益绿（A 股习惯）。与状态色分开，勿复用 --hx-success/--hx-danger。
  return value >= 0 ? 'var(--hx-rise)' : 'var(--hx-fall)';
};

export default function AdminStrategies() {
  const [categories, setCategories] = useState([]);
  const [items, setItems] = useState([]);
  const [state, setState] = useState({ loading: true, error: null });
  const [pageInfo, setPageInfo] = useState({ total: 0, page: 1, pageSize: 50 });
  const [query, setQuery] = useState({ q: '', status: undefined, categoryId: undefined, page: 1, pageSize: 50 });
  const [qInput, setQInput] = useState('');
  const [detail, setDetail] = useState({ open: false, loading: false, data: null, error: null });
  // 请求序号：快速输入/切换筛选时忽略过期响应，避免旧结果覆盖新结果。
  const requestSeq = useRef(0);

  const load = useCallback((nextQuery) => {
    const seq = ++requestSeq.current;
    setState({ loading: true, error: null });
    return typedAdminClient.listAdminStrategies({
      q: nextQuery.q?.trim() || undefined,
      status: nextQuery.status,
      categoryId: nextQuery.categoryId,
      includeDescendants: true,
      page: nextQuery.page,
      pageSize: nextQuery.pageSize
    }).then((response) => {
      if (seq !== requestSeq.current) return;
      setItems(Array.isArray(response?.items) ? response.items : []);
      setPageInfo({
        total: response?.total ?? 0,
        page: response?.page ?? nextQuery.page,
        pageSize: response?.pageSize ?? nextQuery.pageSize
      });
      setState({ loading: false, error: null });
    }).catch((error) => {
      if (seq !== requestSeq.current) return;
      setItems([]);
      setState({ loading: false, error });
    });
  }, []);

  useEffect(() => { load(query); }, [load, query]);

  useEffect(() => {
    typedAdminClient.listStrategyCategories()
      .then((response) => setCategories(Array.isArray(response?.items) ? response.items : []))
      .catch(() => setCategories([]));
  }, []);

  // 筛选/搜索变更后回到第 1 页。
  const updateFilter = (patch) => setQuery((current) => ({ ...current, ...patch, page: 1 }));

  const openDetail = (strategyId) => {
    setDetail({ open: true, loading: true, data: null, error: null });
    typedAdminClient.getAdminStrategy(strategyId)
      .then((data) => setDetail({ open: true, loading: false, data, error: null }))
      .catch((error) => setDetail({ open: true, loading: false, data: null, error }));
  };

  const columns = [
    { title: '策略名称', dataIndex: 'name', key: 'name' },
    { title: '创建用户', dataIndex: 'ownerName', key: 'ownerName', render: (value) => value || '--' },
    {
      title: '策略分类', dataIndex: 'categories', key: 'categories',
      render: (values) => (Array.isArray(values) && values.length
        ? <Space size={[4, 4]} wrap>{values.map((category) => <Tag key={category.id}>{category.name}</Tag>)}</Space>
        : <Text type="secondary">未分类</Text>)
    },
    { title: '状态', dataIndex: 'status', key: 'status', render: statusTag },
    { title: '创建时间', dataIndex: 'createdAt', key: 'createdAt', render: formatDate },
    {
      title: '最近收益', dataIndex: 'lastTotalReturn', key: 'lastTotalReturn',
      render: (value) => <span style={{ color: percentTone(value) }}>{formatPercent(value)}</span>
    },
    {
      title: '最近回撤', dataIndex: 'lastMaxDrawdown', key: 'lastMaxDrawdown',
      render: (value) => <span style={{ color: percentTone(value) }}>{formatPercent(value)}</span>
    },
    { title: '最后回测', dataIndex: 'lastBacktestAt', key: 'lastBacktestAt', render: formatDate },
    {
      title: '操作', key: 'action',
      render: (_, record) => (
        <Button type="link" icon={<EyeOutlined />} onClick={() => openDetail(record.id)}>查看</Button>
      )
    }
  ];

  const categoryTreeData = useMemo(() => buildCategoryTree(categories), [categories]);
  const emptyHint = '暂无策略（管理员可查看全平台策略；如为空请确认策略是否已创建）';

  return (
    <div className="admin-strategies-page">
      <div className="st-head">
        <div>
          <Title level={4} style={{ margin: 0 }}>策略管理</Title>
          <Text type="secondary">只读查看全平台策略（分类筛选含子分类）</Text>
        </div>
        <Button icon={<ReloadOutlined />} onClick={() => load(query)} loading={state.loading}>刷新</Button>
      </div>

      <Card style={{ marginBottom: 16 }}>
        <Space wrap>
          <TreeSelect
            allowClear
            treeDefaultExpandAll
            showSearch
            treeNodeFilterProp="title"
            placeholder="策略分类（含子分类）"
            style={{ width: 240 }}
            value={query.categoryId}
            onChange={(value) => updateFilter({ categoryId: value })}
            treeData={categoryTreeData}
          />
          <Select
            allowClear
            placeholder="状态"
            style={{ width: 140 }}
            value={query.status}
            onChange={(value) => updateFilter({ status: value })}
            options={[
              { value: 'draft', label: '草稿' },
              { value: 'active', label: '启用' },
              { value: 'archived', label: '已归档' }
            ]}
          />
          <Input.Search
            allowClear
            placeholder="搜索策略名称"
            style={{ width: 240 }}
            value={qInput}
            onChange={(event) => {
              setQInput(event.target.value);
              if (event.target.value === '') updateFilter({ q: '' });
            }}
            onSearch={(value) => updateFilter({ q: value })}
          />
        </Space>
      </Card>

      {state.error && (
        <Card style={{ marginBottom: 16 }}>
          <Text type="danger">策略列表加载失败：{state.error?.response?.data?.message || state.error.message || '请稍后重试'}</Text>
          <Button style={{ marginLeft: 12 }} onClick={() => load(query)}>重试</Button>
        </Card>
      )}

      <Card>
        <Table
          rowKey="id"
          size="small"
          loading={state.loading}
          columns={columns}
          dataSource={items}
          pagination={{
            current: pageInfo.page,
            pageSize: pageInfo.pageSize,
            total: pageInfo.total,
            showSizeChanger: true,
            pageSizeOptions: [20, 50, 100],
            showTotal: (total) => `共 ${total} 个策略`
          }}
          onChange={(pagination) => setQuery((current) => ({ ...current, page: pagination.current, pageSize: pagination.pageSize }))}
          locale={{ emptyText: emptyHint }}
        />
      </Card>

      <Drawer
        title={detail.data ? `策略详情：${detail.data.name}` : '策略详情'}
        width={720}
        open={detail.open}
        onClose={() => setDetail({ open: false, loading: false, data: null, error: null })}
      >
        {detail.loading && <Text type="secondary">正在加载策略详情</Text>}
        {detail.error && <Text type="danger">详情加载失败：{detail.error?.response?.data?.message || detail.error.message}</Text>}
        {detail.data && (
          <Descriptions column={1} size="small" bordered>
            <Descriptions.Item label="策略 ID">{detail.data.id}</Descriptions.Item>
            <Descriptions.Item label="创建用户">{detail.data.ownerName || detail.data.ownerId}</Descriptions.Item>
            <Descriptions.Item label="状态">{statusTag(detail.data.status)}</Descriptions.Item>
            <Descriptions.Item label="策略分类">
              {detail.data.categories?.length
                ? detail.data.categories.map((category) => <Tag key={category.id}>{category.name}</Tag>)
                : <Text type="secondary">未分类</Text>}
            </Descriptions.Item>
            <Descriptions.Item label="创建时间">{formatDate(detail.data.createdAt)}</Descriptions.Item>
            <Descriptions.Item label="更新时间">{formatDate(detail.data.updatedAt)}</Descriptions.Item>
            <Descriptions.Item label="当前版本">
              {detail.data.currentVersion ? `v${detail.data.currentVersion.versionNo}` : '--'}
            </Descriptions.Item>
            <Descriptions.Item label="版本参数">
              <pre className="st-code">{JSON.stringify(detail.data.currentVersion?.parameters || {}, null, 2)}</pre>
            </Descriptions.Item>
            <Descriptions.Item label="策略代码">
              <pre className="st-code">{detail.data.currentVersion?.code || '--'}</pre>
            </Descriptions.Item>
          </Descriptions>
        )}
        {!detail.loading && !detail.error && !detail.data && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无详情" />}
      </Drawer>
    </div>
  );
}
