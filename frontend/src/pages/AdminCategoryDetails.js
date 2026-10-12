import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Alert, Button, Card, Col, Empty, Modal, Row, Select, Space, Statistic,
  Table, Tag, Typography, message
} from 'antd';
import { ArrowLeftOutlined, DeleteOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

// 与「我的策略」用同一套中文，避免同一个状态在两个页面叫法不同
const STRATEGY_STATUS = { draft: '草稿', active: '启用', archived: '已归档' };
const STRATEGY_STATUS_COLOR = { draft: 'default', active: 'success', archived: 'warning' };

export default function AdminCategoryDetails() {
  const { categoryId } = useParams();
  const navigate = useNavigate();

  const [state, setState] = useState({ loading: true, category: null, strategies: [], items: [], error: null });
  const [pickerOpen, setPickerOpen] = useState(false);
  const [options, setOptions] = useState([]);
  const [searching, setSearching] = useState(false);
  const [selected, setSelected] = useState([]);
  const [assigning, setAssigning] = useState(false);

  const load = useCallback(async () => {
    setState((previous) => ({ ...previous, loading: true, error: null }));
    const [detail, strategies, list] = await Promise.allSettled([
      typedAdminClient.getStrategyCategory(categoryId),
      typedAdminClient.listCategoryStrategies(categoryId),
      typedAdminClient.listStrategyCategories()
    ]);
    if (detail.status === 'rejected') {
      setState({ loading: false, category: null, strategies: [], items: [], error: detail.reason });
      return;
    }
    setState({
      loading: false,
      category: detail.value,
      strategies: strategies.status === 'fulfilled' ? strategies.value : [],
      items: list.status === 'fulfilled' ? list.value.items : [],
      error: null
    });
  }, [categoryId]);

  useEffect(() => { load(); }, [load]);

  const category = state.category;

  // 子分类数与「含子分类累计」在前端算：后端只给直接关联数，避免两种口径混在一个字段里
  const subtree = useMemo(() => {
    const ids = new Set([categoryId]);
    const queue = [categoryId];
    while (queue.length > 0) {
      const current = queue.shift();
      for (const item of state.items) {
        if (item.parentId === current && !ids.has(item.id)) {
          ids.add(item.id);
          queue.push(item.id);
        }
      }
    }
    let total = 0;
    for (const item of state.items) {
      if (ids.has(item.id)) total += item.strategyCount || 0;
    }
    return { childCount: state.items.filter((item) => item.parentId === categoryId).length, totalInSubtree: total };
  }, [state.items, categoryId]);

  const search = useCallback(async (query) => {
    setSearching(true);
    try {
      const found = await typedAdminClient.searchStrategies(query, 20);
      setOptions(found);
    } catch (error) {
      setOptions([]);
    } finally {
      setSearching(false);
    }
  }, []);

  const openPicker = () => {
    setSelected([]);
    setPickerOpen(true);
    search('');
  };

  const assign = async () => {
    if (selected.length === 0) {
      message.warning('请至少选择一个策略');
      return;
    }
    setAssigning(true);
    try {
      const updated = await typedAdminClient.assignCategoryStrategies(categoryId, selected);
      message.success(`已归入 ${selected.length} 个策略`);
      setState((previous) => ({ ...previous, strategies: updated }));
      setPickerOpen(false);
      await load();
    } catch (error) {
      message.error(`归入失败：${error?.payload?.message || error?.message || '请稍后重试'}`);
    } finally {
      setAssigning(false);
    }
  };

  const unassign = async (strategyId) => {
    try {
      await typedAdminClient.unassignCategoryStrategy(categoryId, strategyId);
      message.success('已移出该分类');
      await load();
    } catch (error) {
      message.error(`移出失败：${error?.payload?.message || error?.message || '请稍后重试'}`);
    }
  };

  if (state.error?.status === 404 || state.error?.response?.status === 404) {
    return <Alert type="warning" showIcon message="分类不存在" description="它可能已被删除。" action={<Button onClick={() => navigate('/admin/categories')}>返回列表</Button>} />;
  }
  if (state.error) {
    return <Alert type="error" showIcon message="分类详情暂时不可用" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!category) {
    return <Card loading />;
  }

  const assignedIds = new Set(state.strategies.map((item) => item.id));
  const columns = [
    { title: '策略名称', dataIndex: 'name', key: 'name', render: (text, record) => <Text strong>{text}</Text> },
    { title: '归属人', dataIndex: 'ownerName', key: 'ownerName', render: (value) => value || <Text type="secondary">--</Text> },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      render: (value) => <Tag color={STRATEGY_STATUS_COLOR[value] || 'default'}>{STRATEGY_STATUS[value] || value}</Tag>
    },
    {
      title: '操作',
      key: 'action',
      render: (_, record) => (
        <Button type="link" size="small" danger icon={<DeleteOutlined />} onClick={() => unassign(record.id)}>移出</Button>
      )
    }
  ];

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 16, marginBottom: 16, flexWrap: 'wrap' }}>
        <div>
          <Button type="link" size="small" icon={<ArrowLeftOutlined />} style={{ paddingLeft: 0 }} onClick={() => navigate('/admin/categories')}>
            返回分类列表
          </Button>
          <Title level={3} style={{ margin: '4px 0 0' }}>
            {category.name}
            {category.visibility === 'private' && <Tag style={{ marginLeft: 8 }}>私有</Tag>}
          </Title>
          <Space wrap size={[4, 4]} style={{ marginTop: 6 }}>
            <Text type="secondary">父分类：{category.parentName || '无（顶级）'}</Text>
            {(category.tags || []).map((tag) => <Tag key={tag} color="blue">{tag}</Tag>)}
          </Space>
        </div>
        <Space>
          <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
          <Button type="primary" icon={<PlusOutlined />} onClick={openPicker}>添加策略</Button>
        </Space>
      </div>

      {category.description && (
        <Card style={{ marginBottom: 16 }}>
          <Text>{category.description}</Text>
        </Card>
      )}

      <Row gutter={16} style={{ marginBottom: 16 }}>
        <Col span={8}>
          <Card><Statistic title="直接关联策略" value={category.strategyCount ?? 0} /></Card>
        </Col>
        <Col span={8}>
          <Card><Statistic title="子分类数" value={subtree.childCount} /></Card>
        </Col>
        <Col span={8}>
          <Card><Statistic title="含子分类累计" value={subtree.totalInSubtree} /></Card>
        </Col>
      </Row>

      <Card title="关联策略" extra={<Text type="secondary">只统计未被删除的策略</Text>}>
        <Table
          rowKey="id"
          size="small"
          loading={state.loading && state.strategies.length === 0}
          columns={columns}
          dataSource={state.strategies}
          pagination={{ pageSize: 10, hideOnSinglePage: true }}
          locale={{ emptyText: '该分类下还没有策略，点右上角「添加策略」归入' }}
        />
      </Card>

      <Modal
        title="添加策略"
        open={pickerOpen}
        onCancel={() => setPickerOpen(false)}
        onOk={assign}
        confirmLoading={assigning}
        okText="归入"
        cancelText="取消"
      >
        <Text type="secondary">按名称搜索全平台策略；已在本分类中的不会再显示。</Text>
        <Select
          mode="multiple"
          style={{ width: '100%', marginTop: 12 }}
          placeholder="输入策略名称搜索"
          value={selected}
          onChange={setSelected}
          onSearch={search}
          filterOption={false}
          loading={searching}
          notFoundContent={searching ? '搜索中…' : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="没有匹配的策略" />}
          options={options
            .filter((option) => !assignedIds.has(option.id))
            .map((option) => ({
              label: `${option.name}${option.ownerName ? ` · ${option.ownerName}` : ''}`,
              value: option.id
            }))}
        />
      </Modal>
    </div>
  );
}
