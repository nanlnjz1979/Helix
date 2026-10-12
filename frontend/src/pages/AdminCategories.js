import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Alert, Button, Card, Col, Empty, Form, Input, Modal, Popconfirm, Row, Select, Space,
  Statistic, Table, Tag, TreeSelect, Typography, message
} from 'antd';
import { DeleteOutlined, EditOutlined, EyeOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import ReactECharts from 'echarts-for-react';
import { typedAdminClient } from '../services/typedHelixApi';
import useThemePreference from '../theme/useThemePreference';

const { Title, Text } = Typography;

const integer = (value) => Number(value || 0).toLocaleString('zh-CN');

function formatDateTime(value) {
  if (!value) return '--';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '--' : date.toLocaleString('zh-CN');
}

/** 用扁平的 parentId 在前端拼树；后端不出树接口，省一次往返。 */
function buildTree(items) {
  const byParent = new Map();
  items.forEach((item) => {
    const key = item.parentId || '';
    if (!byParent.has(key)) byParent.set(key, []);
    byParent.get(key).push(item);
  });
  const make = (parentKey) => (byParent.get(parentKey) || []).map((node) => {
    const children = make(node.id);
    return { title: node.name, value: node.id, key: node.id, children: children.length ? children : undefined };
  });
  return make('');
}

/** 编辑时不能把分类挂到自己或自己的后代下，这里先把这些节点挑出来禁掉。 */
function descendantIds(items, rootId) {
  const result = new Set([rootId]);
  const queue = [rootId];
  while (queue.length > 0) {
    const current = queue.shift();
    for (const item of items) {
      if (item.parentId === current && !result.has(item.id)) {
        result.add(item.id);
        queue.push(item.id);
      }
    }
  }
  return result;
}

export default function AdminCategories() {
  const navigate = useNavigate();
  const { theme } = useThemePreference();
  const dark = theme === 'dark';

  const [state, setState] = useState({ loading: true, items: [], tags: [], statistics: null, error: null });
  const [selectedTags, setSelectedTags] = useState([]);
  const [selectedCategory, setSelectedCategory] = useState(null);
  const [editing, setEditing] = useState(null);          // null=关闭；{} = 新建；{...} = 编辑
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm();

  const load = useCallback(async () => {
    setState((previous) => ({ ...previous, loading: true, error: null }));
    const [listResult, statsResult] = await Promise.allSettled([
      typedAdminClient.listStrategyCategories(),
      typedAdminClient.getStrategyCategoryStatistics()
    ]);
    setState((previous) => ({
      loading: false,
      items: listResult.status === 'fulfilled' ? listResult.value.items : previous.items,
      tags: listResult.status === 'fulfilled' ? listResult.value.tags : previous.tags,
      statistics: statsResult.status === 'fulfilled' ? statsResult.value : previous.statistics,
      error: listResult.status === 'rejected' ? listResult.reason : (statsResult.status === 'rejected' ? statsResult.reason : null)
    }));
  }, []);

  useEffect(() => { load(); }, [load]);

  const items = state.items;
  const treeData = useMemo(() => buildTree(items), [items]);
  const parentById = useMemo(() => new Map(items.map((item) => [item.id, item.parentId])), [items]);

  // 标签筛选是「或」关系；层级筛选是「该分类或它的后代」
  const filtered = useMemo(() => {
    const inSubtree = (item) => {
      if (!selectedCategory) return true;
      let cursor = item.id;
      while (cursor) {
        if (cursor === selectedCategory) return true;
        cursor = parentById.get(cursor);
      }
      return false;
    };
    return items.filter((item) => {
      const tagOk = selectedTags.length === 0 || (item.tags || []).some((tag) => selectedTags.includes(tag));
      return tagOk && inSubtree(item);
    });
  }, [items, selectedTags, selectedCategory, parentById]);

  const palette = useMemo(() => ({
    axis: dark ? '#9AACAE' : '#5C6B7A',
    split: dark ? '#1F2C31' : '#E7ECF1',
    bar: dark ? '#69b1ff' : '#1677ff'
  }), [dark]);
  const distribution = useMemo(() => state.statistics?.categoryDistribution || [], [state.statistics]);
  const distributionOption = useMemo(() => ({
    animationDuration: 300,
    grid: { left: 4, right: 32, top: 8, bottom: 4, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, valueFormatter: (value) => integer(value) },
    xAxis: { type: 'value', minInterval: 1, axisLabel: { color: palette.axis, fontSize: 11 }, splitLine: { lineStyle: { color: palette.split, type: 'dashed' } } },
    yAxis: { type: 'category', inverse: true, data: distribution.map((item) => item.name), axisLabel: { color: palette.axis, fontSize: 11 }, axisLine: { lineStyle: { color: palette.split } } },
    series: [{
      type: 'bar',
      barWidth: '50%',
      itemStyle: { color: palette.bar },
      label: { show: true, position: 'right', color: palette.axis, fontSize: 11 },
      data: distribution.map((item) => item.strategyCount)
    }]
  }), [distribution, palette]);

  // 编辑时把「自己 + 后代」从父级候选里剪掉，避免选出必然成环的组合（后端也会再拦一次）
  const parentTreeData = useMemo(() => {
    if (!editing?.id) return treeData;
    const blocked = descendantIds(items, editing.id);
    const prune = (nodes) => nodes
      .filter((node) => !blocked.has(node.value))
      .map((node) => ({ ...node, children: node.children ? prune(node.children) : undefined }));
    return prune(treeData);
  }, [treeData, items, editing]);

  const openCreate = () => setEditing({});

  const openEdit = (record) => setEditing(record);

  const submit = async (values) => {
    setSaving(true);
    const body = {
      name: values.name,
      description: values.description || null,
      parentId: values.parentId || null,
      visibility: values.visibility || 'public',
      sortOrder: 0,
      tags: values.tags || []
    };
    try {
      if (editing?.id) {
        await typedAdminClient.updateStrategyCategory(editing.id, body);
        message.success('分类已更新');
      } else {
        await typedAdminClient.createStrategyCategory(body);
        message.success('分类已创建');
      }
      setEditing(null);
      await load();
    } catch (error) {
      const detail = error?.payload?.message || error?.message || '请稍后重试';
      message.error(`${editing?.id ? '更新' : '创建'}失败：${detail}`);
    } finally {
      setSaving(false);
    }
  };

  const remove = async (record) => {
    try {
      await typedAdminClient.deleteStrategyCategory(record.id);
      message.success('分类已删除');
      await load();
    } catch (error) {
      message.error(`删除失败：${error?.payload?.message || error?.message || '请稍后重试'}`);
    }
  };

  if (state.error?.response?.status === 403 || state.error?.status === 403) {
    return <Alert type="error" showIcon message="没有策略分类权限" description="请联系系统管理员开通 ADMIN_STRATEGY_CATEGORY_MANAGE 权限。" action={<Button onClick={load}>重试</Button>} />;
  }

  const columns = [
    {
      title: '分类名称',
      dataIndex: 'name',
      key: 'name',
      render: (text, record) => (
        <Space>
          <Text strong>{text}</Text>
          {record.visibility === 'private' && <Tag>私有</Tag>}
        </Space>
      )
    },
    { title: '父分类', dataIndex: 'parentName', key: 'parentName', render: (value) => value || <Text type="secondary">无</Text> },
    {
      title: '策略数量',
      dataIndex: 'strategyCount',
      key: 'strategyCount',
      render: (count, record) => (
        <Button type="link" size="small" onClick={() => navigate(`/admin/categories/${record.id}`)}>
          {integer(count)}
        </Button>
      )
    },
    {
      title: '标签',
      key: 'tags',
      render: (_, record) => (
        (record.tags || []).length === 0
          ? <Text type="secondary">无</Text>
          : <Space wrap size={[4, 4]}>{(record.tags || []).map((tag) => <Tag key={tag} color="blue">{tag}</Tag>)}</Space>
      )
    },
    { title: '创建时间', dataIndex: 'createdAt', key: 'createdAt', render: formatDateTime },
    {
      title: '操作',
      key: 'action',
      render: (_, record) => (
        <Space size="small">
          <Button type="link" size="small" icon={<EyeOutlined />} onClick={() => navigate(`/admin/categories/${record.id}`)}>查看</Button>
          <Button type="link" size="small" icon={<EditOutlined />} onClick={() => openEdit(record)}>编辑</Button>
          <Popconfirm
            title="确定删除这个分类吗？"
            description="关联的策略不会被删除，只是不再属于该分类。"
            okText="删除"
            cancelText="取消"
            onConfirm={() => remove(record)}
          >
            <Button type="link" size="small" danger icon={<DeleteOutlined />}>删除</Button>
          </Popconfirm>
        </Space>
      )
    }
  ];

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 16, marginBottom: 16, flexWrap: 'wrap' }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>策略分类</Title>
          <Text type="secondary">管理员维护的策略分类体系，与「人员类别」（权益/计费）无关</Text>
        </div>
        <Space>
          <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
          <Button type="primary" icon={<PlusOutlined />} onClick={openCreate}>创建分类</Button>
        </Space>
      </div>

      {state.error && (
        <Alert
          type="warning"
          showIcon
          style={{ marginBottom: 16 }}
          message="部分数据未能加载"
          description="分类列表或统计接口返回失败，下面展示的可能是旧数据。"
        />
      )}

      <Row gutter={16} style={{ marginBottom: 16 }}>
        <Col span={8}>
          <Card><Statistic title="分类总数" value={state.statistics?.totalCategories ?? 0} /></Card>
        </Col>
        <Col span={8}>
          <Card><Statistic title="关联策略总数" value={state.statistics?.totalStrategies ?? 0} /></Card>
        </Col>
        <Col span={8}>
          <Card>
            <Statistic
              title="平均每分类策略数"
              value={state.statistics ? state.statistics.averageStrategiesPerCategory.toFixed(1) : '0.0'}
            />
          </Card>
        </Col>
      </Row>

      <Row gutter={16} style={{ marginBottom: 16 }}>
        <Col span={12}>
          <Card title="分类分布" extra={<Text type="secondary">仅含有策略的分类</Text>}>
            {distribution.length === 0
              ? <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', height: 300 }}><Empty description="还没有策略被归入分类" /></div>
              : <ReactECharts option={distributionOption} style={{ height: 300, width: '100%' }} opts={{ renderer: 'canvas' }} notMerge />}
          </Card>
        </Col>
        <Col span={12}>
          <Card title="筛选">
            <div style={{ marginBottom: 8 }}><Text strong>按标签</Text></div>
            <Select
              mode="multiple"
              placeholder="选择标签"
              value={selectedTags}
              onChange={setSelectedTags}
              style={{ width: '100%' }}
              allowClear
              options={(state.tags || []).map((tag) => ({ label: tag, value: tag }))}
            />
            <div style={{ marginTop: 16, marginBottom: 8 }}>
              <Text strong>按层级</Text>
              {selectedCategory && (
                <Button type="link" size="small" onClick={() => setSelectedCategory(null)}>清空</Button>
              )}
            </div>
            <TreeSelect
              treeData={treeData}
              placeholder="选择分类（含其子分类）"
              style={{ width: '100%' }}
              allowClear
              treeDefaultExpandAll
              value={selectedCategory}
              onChange={(value) => setSelectedCategory(value ?? null)}
            />
            <div style={{ marginTop: 16 }}>
              <Text type="secondary">已筛选出 {filtered.length} / {items.length} 个分类</Text>
            </div>
          </Card>
        </Col>
      </Row>

      <Card title="分类列表">
        <Table
          rowKey="id"
          size="small"
          loading={state.loading && items.length === 0}
          columns={columns}
          dataSource={filtered}
          pagination={{ pageSize: 10, hideOnSinglePage: true }}
          locale={{ emptyText: items.length === 0 ? '还没有分类，点右上角「创建分类」开始' : '没有符合筛选条件的分类' }}
        />
      </Card>

      <Modal
        title={editing?.id ? '编辑分类' : '创建分类'}
        open={editing !== null}
        onCancel={() => setEditing(null)}
        onOk={() => form.submit()}
        confirmLoading={saving}
        okText={editing?.id ? '保存' : '创建'}
        cancelText="取消"
        destroyOnHidden
      >
        {/* 用 key + initialValues 初始化，而不是在打开时 setFieldsValue：
            后者会在 Form 还没挂载时调用，触发「form 未连接」警告 */}
        <Form
          form={form}
          key={editing?.id || 'new'}
          layout="vertical"
          onFinish={submit}
          initialValues={{
            name: editing?.name || '',
            description: editing?.description || '',
            parentId: editing?.parentId || undefined,
            visibility: editing?.visibility || 'public',
            tags: editing?.tags || []
          }}
        >
          <Form.Item name="name" label="分类名称" rules={[{ required: true, message: '请输入分类名称' }, { max: 120, message: '不能超过 120 个字符' }]}>
            <Input placeholder="例如：趋势跟踪" />
          </Form.Item>
          <Form.Item name="description" label="分类描述">
            <Input.TextArea rows={3} placeholder="可选" maxLength={2000} showCount />
          </Form.Item>
          <Form.Item name="parentId" label="父分类">
            <TreeSelect
              treeData={parentTreeData}
              placeholder="不选则为顶级分类"
              allowClear
              treeDefaultExpandAll
              showSearch
              treeNodeFilterProp="title"
            />
          </Form.Item>
          <Form.Item name="tags" label="标签" extra="最多 20 个，单个不超过 60 个字符">
            <Select mode="tags" placeholder="输入后回车添加" tokenSeparators={[',', '，']} />
          </Form.Item>
          <Form.Item name="visibility" label="可见性" extra="暂未被前端消费，仅作为分类属性保留">
            <Select options={[{ label: '公开', value: 'public' }, { label: '私有', value: 'private' }]} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
