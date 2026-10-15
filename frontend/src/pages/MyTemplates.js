import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Drawer, Popconfirm, Space, Tag, Tooltip, Typography, message } from 'antd';
import Table from '../components/SkeletonTable';
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { typedMyTemplateClient } from '../services/typedHelixApi';

const statusLabels = {
  draft: ['草稿', 'default'], reviewing: ['审核中', 'processing'], published: ['已发布', 'success'],
  rejected: ['已驳回', 'error'], offline: ['已下线', 'warning']
};

/** 列表里的时间列统一按本地时间展示；拿不到值就占位，不要显示 Invalid Date。 */
function formatDateTime(value) {
  if (!value) return '--';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '--' : date.toLocaleString('zh-CN');
}

/**
 * 某个状态下作者能做的事。
 * 后端只有「提交审核」和「基于模板开新版本」两个作者侧动作（没有撤回/下线/删除），
 * 所以这里按状态映射：草稿→提交审核，已发布/已驳回/已下线→创建新版本，审核中→无事可做。
 */
function actionKind(status) {
  if (status === 'draft') return 'submit';
  if (status === 'published' || status === 'rejected' || status === 'offline') return 'newVersion';
  return null;
}

/**
 * 被驳回时状态标签的悬浮说明。
 * 驳回原因和「发布费已退回」原来各占一列/一段标签文案，但只有驳回行用得上，
 * 其余行全是占位符——收进 tooltip，列表就少一列宽度。
 */
function rejectionNote(item) {
  if (item.status !== 'rejected') return null;
  return <div>
    <div>发布费已全额退回</div>
    {item.rejectionReason ? <div>驳回原因：{item.rejectionReason}</div> : null}
  </div>;
}

export default function MyTemplates() {
  const navigate = useNavigate();
  const [items, setItems] = useState([]);
  const [state, setState] = useState({ loading: true, error: null });
  // 正在提交审核的那一行（按版本 id 记），避免整张表一起转圈。
  const [submittingVersionId, setSubmittingVersionId] = useState(null);
  // 审核流水抽屉：记录打开的是哪个模板，以及它自己的加载/错误状态。
  const [reviewDrawer, setReviewDrawer] = useState({ open: false, template: null, loading: false, error: null, items: [] });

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

  const newVersionUrl = (item) => `/my-templates/new?templateId=${encodeURIComponent(item.templateId)}`
    + `&name=${encodeURIComponent(item.name)}`;

  const submitForReview = async (item) => {
    setSubmittingVersionId(item.templateVersionId);
    try {
      await typedMyTemplateClient.submitReview(item.templateId, item.templateVersionId);
      message.success('模板已提交审核，发布费已冻结');
      await load();
    } catch (error) {
      message.error(error?.message || '提交审核失败');
    } finally {
      setSubmittingVersionId(null);
    }
  };

  /**
   * 打开审核流水。先开抽屉再请求，失败只影响抽屉内部——列表本身不该因为一次流水请求而变空。
   * 回填前校验 templateId 是否还是当前打开的那个，避免快速连点两次时旧响应覆盖新内容。
   */
  const openReviews = async (item) => {
    setReviewDrawer({ open: true, template: item, loading: true, error: null, items: [] });
    try {
      const value = await typedMyTemplateClient.reviews(item.templateId);
      setReviewDrawer((current) => (current.template?.templateId === item.templateId
        ? { ...current, loading: false, items: Array.isArray(value) ? value : [] }
        : current));
    } catch (error) {
      setReviewDrawer((current) => (current.template?.templateId === item.templateId
        ? { ...current, loading: false, error: error?.message || '审核记录加载失败' }
        : current));
    }
  };

  const columns = [
    { title: '模板名称', dataIndex: 'name', key: 'name' },
    { title: '版本', dataIndex: 'versionNo', key: 'versionNo', render: (value) => `v${value}` },
    { title: '状态', dataIndex: 'status', key: 'status', render: (value, item) => {
      const [label, color] = statusLabels[value] || [value, 'default'];
      const tag = <Tag color={color}>{label}</Tag>;
      const note = rejectionNote(item);
      return note ? <Tooltip title={note}>{tag}</Tooltip> : tag;
    } },
    { title: '发布费', dataIndex: 'publishFeePoints', key: 'publishFeePoints', render: (value) => `${value || 0} 积分` },
    { title: '克隆价格', dataIndex: 'clonePricePoints', key: 'clonePricePoints', render: (value) => `${value || 0} 积分` },
    { title: '标签', dataIndex: 'tags', key: 'tags', render: (values) => (values || []).map((tag) => <Tag key={tag}>{tag}</Tag>) },
    { title: '提交时间', dataIndex: 'createdAt', key: 'createdAt', render: (value) => <span title={value}>{formatDateTime(value)}</span> },
    { title: '操作', key: 'actions', render: (_, item) => {
      const kind = actionKind(item.status);
      const actions = [];
      if (kind === 'submit') {
        actions.push(<Popconfirm
          key="submit"
          title="提交审核？"
          description="提交后发布费会被冻结；审核不通过会全额退回。"
          okText="确认提交"
          cancelText="再想想"
          onConfirm={() => submitForReview(item)}
        >
          <Button type="link" size="small" style={{ paddingInline: 0 }} loading={submittingVersionId === item.templateVersionId}>
            提交审核
          </Button>
        </Popconfirm>);
      } else if (kind === 'newVersion') {
        actions.push(<Button key="newVersion" type="link" size="small" style={{ paddingInline: 0 }} onClick={() => navigate(newVersionUrl(item))}>
          创建新版本
        </Button>);
      }
      // 草稿还没提交过审核，流水必然是空的，不给入口。
      if (item.status !== 'draft') {
        actions.push(<Button key="reviews" type="link" size="small" style={{ paddingInline: 0 }} onClick={() => openReviews(item)}>
          审核记录
        </Button>);
      }
      // 审核中只能等管理员处理；给个占位符，别留空白单元格。
      return actions.length > 0
        ? <Space size={12}>{actions}</Space>
        : <Typography.Text type="secondary">-</Typography.Text>;
    } }
  ];

  return <div>
    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16 }}>
      <div><Typography.Title level={2} style={{ margin: 0 }}>我的模板</Typography.Title><Typography.Text type="secondary">个人模板需要管理员审核后进入模板库。</Typography.Text></div>
      <Space><Button icon={<ReloadOutlined />} onClick={load}>刷新</Button><Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/my-templates/new')}>发布模板</Button></Space>
    </div>
    {state.error && <Alert type="error" showIcon message="我的模板加载失败" description={state.error.message || '请稍后重试'} action={<Button onClick={load}>重试</Button>} style={{ marginBottom: 16 }} />}
    <Card>
      <Table
        loading={state.loading}
        rowKey="templateVersionId"
        columns={columns}
        dataSource={items}
        pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
        locale={{ emptyText: '还没有模板，先发布一个策略模板' }}
      />
    </Card>
    <Drawer
      open={reviewDrawer.open}
      width={560}
      title={reviewDrawer.template ? `审核记录 · ${reviewDrawer.template.name}` : '审核记录'}
      onClose={() => setReviewDrawer((current) => ({ ...current, open: false }))}
    >
      {reviewDrawer.error && <Alert type="error" showIcon message="审核记录加载失败" description={reviewDrawer.error} style={{ marginBottom: 12 }} />}
      <Table
        size="small"
        rowKey="id"
        loading={reviewDrawer.loading}
        dataSource={reviewDrawer.items}
        pagination={false}
        locale={{ emptyText: '这个模板还没有提交过审核' }}
        columns={[
          { title: '提交时间', dataIndex: 'submittedAt', key: 'submittedAt', width: 150, render: (value) => <span title={value}>{formatDateTime(value)}</span> },
          { title: '状态', dataIndex: 'status', key: 'status', width: 90, render: (value) => {
            const [label, color] = statusLabels[value] || [value, 'default'];
            return <Tag color={color}>{label}</Tag>;
          } },
          { title: '决定时间', dataIndex: 'decidedAt', key: 'decidedAt', width: 150, render: (value) => (value ? <span title={value}>{formatDateTime(value)}</span> : '-') },
          { title: '决定理由', dataIndex: 'decisionReason', key: 'decisionReason', render: (value) => value || '-' }
        ]}
      />
    </Drawer>
  </div>;
}
