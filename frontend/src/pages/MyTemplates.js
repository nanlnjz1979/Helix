import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Drawer, Input, Popconfirm, Select, Space, Tag, Tooltip, Typography, message } from 'antd';
import Table from '../components/SkeletonTable';
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { Link, useNavigate } from 'react-router-dom';
import { typedEntitlementClient, typedMyTemplateClient } from '../services/typedHelixApi';
import './myTemplates.css';

const statusLabels = {
  draft: ['草稿', 'default'], reviewing: ['审核中', 'processing'], published: ['已发布', 'success'],
  rejected: ['已驳回', 'error'], offline: ['已下线', 'warning']
};

// 筛选项的 value 与后端状态字面量一致，'all' 是前端自己的「不筛」哨兵
const statusFilters = [
  { value: 'all', label: '全部状态' },
  { value: 'draft', label: '草稿' },
  { value: 'reviewing', label: '审核中' },
  { value: 'published', label: '已发布' },
  { value: 'rejected', label: '已驳回' },
  { value: 'offline', label: '已下线' }
];

/** 列表里的时间列统一按本地时间展示；拿不到值就占位，不要显示 Invalid Date。 */
function formatDateTime(value) {
  if (!value) return '--';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '--' : date.toLocaleString('zh-CN');
}

/** 积分是整数口径，按需保留一位小数，免得 BigDecimal 序列化出来的「42.0000」直接露给用户。 */
function formatPoints(value) {
  const number = Number(value === null || value === undefined ? 0 : value);
  if (!Number.isFinite(number)) return '0';
  return Number.isInteger(number) ? String(number) : number.toFixed(1);
}

/**
 * 某个状态下作者能做的事。
 * 后端作者侧只有提交审核、撤回、创建新版本、删除四个动作，审核中只能等管理员处理。
 */
function actionKind(status) {
  if (status === 'draft') return 'submit';
  if (status === 'reviewing') return 'withdraw';
  if (status === 'published' || status === 'rejected' || status === 'offline') return 'newVersion';
  return null;
}

/**
 * 被驳回时状态标签的悬浮说明。
 * 驳回原因和「发布费已退回」只有驳回行用得上，收进 tooltip，列表就少两列占位符。
 */
function rejectionNote(version) {
  if (version.status !== 'rejected') return null;
  return <div>
    <div>发布费已全额退回</div>
    {version.rejectionReason ? <div>驳回原因：{version.rejectionReason}</div> : null}
  </div>;
}

/**
 * 把后端「一个版本一行」的结果按模板归并成「一个模板一行」。
 *
 * <p>后端没有模板级接口，`mine` 返回的是版本平铺列表；同一个模板发过 3 个版本就会占 3 行，
 * 作者想看的其实是「我有哪几个模板」。归并放在前端做，顺带把每个版本的克隆效果汇总到模板级。</p>
 */
function groupByTemplate(items) {
  const byTemplate = new Map();
  items.forEach((item) => {
    const existing = byTemplate.get(item.templateId);
    if (existing) existing.push(item);
    else byTemplate.set(item.templateId, [item]);
  });
  return [...byTemplate.entries()].map(([templateId, versions]) => {
    const sorted = [...versions].sort((left, right) => right.versionNo - left.versionNo);
    const latest = sorted[0];
    return {
      templateId,
      name: latest.name,
      versions: sorted,
      latest,
      versionCount: sorted.length,
      cloneCount: sorted.reduce((sum, version) => sum + Number(version.cloneCount || 0), 0),
      earnedPoints: sorted.reduce((sum, version) => sum + Number(version.earnedPoints || 0), 0),
      updatedAt: sorted.reduce((newest, version) => (version.createdAt > newest ? version.createdAt : newest),
        latest.createdAt),
      // 只有存在已发布版本时，模板库里才有它的详情可看
      published: sorted.some((version) => version.status === 'published')
    };
  });
}

/** 按状态（取最新版本的状态）与名称关键字过滤模板。 */
function applyFilters(templates, filters) {
  const keyword = filters.keyword.trim().toLowerCase();
  return templates.filter((template) => {
    if (filters.status !== 'all' && template.latest.status !== filters.status) return false;
    if (keyword && !template.name.toLowerCase().includes(keyword)) return false;
    return true;
  });
}

export default function MyTemplates() {
  const navigate = useNavigate();
  const [items, setItems] = useState([]);
  const [state, setState] = useState({ loading: true, error: null });
  // 积分账户单独存：拿不到余额不该把整张模板列表也变成错误页
  const [account, setAccount] = useState(null);
  const [filters, setFilters] = useState({ status: 'all', keyword: '' });
  // 正在处理的那一行（按版本 id 记），避免整张表一起转圈
  const [busyVersionId, setBusyVersionId] = useState(null);
  const [versionDrawer, setVersionDrawer] = useState({ open: false, templateId: null });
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

  const loadAccount = useCallback(() => {
    typedEntitlementClient.getPointsAccount()
      .then((value) => setAccount(value || null))
      .catch(() => setAccount(null));
  }, []);

  useEffect(() => { load(); loadAccount(); }, [load, loadAccount]);

  const templates = useMemo(() => groupByTemplate(items), [items]);
  const visibleTemplates = useMemo(() => applyFilters(templates, filters), [templates, filters]);
  const drawerTemplate = versionDrawer.templateId
    ? templates.find((template) => template.templateId === versionDrawer.templateId)
    : null;

  // 删掉最后一个版本会把模板本身也删掉，这时抽屉留着就没意义了
  useEffect(() => {
    if (versionDrawer.open && versionDrawer.templateId && !drawerTemplate) {
      setVersionDrawer({ open: false, templateId: null });
    }
  }, [versionDrawer.open, versionDrawer.templateId, drawerTemplate]);

  const newVersionUrl = (template) => `/my-templates/new?templateId=${encodeURIComponent(template.templateId)}`
    + `&name=${encodeURIComponent(template.name)}`;

  /** 包一层统一的「单行处理中 + 成功重载」流程，避免三个动作各写一遍。 */
  const runVersionAction = async (version, action, successMessage) => {
    setBusyVersionId(version.templateVersionId);
    try {
      await action();
      message.success(successMessage);
      await load();
      loadAccount();
    } catch (error) {
      message.error(error?.message || '操作失败');
    } finally {
      setBusyVersionId(null);
    }
  };

  const submitForReview = (templateId, version) => runVersionAction(version,
    () => typedMyTemplateClient.submitReview(templateId, version.templateVersionId),
    '模板已提交审核，发布费已冻结');

  const withdrawReview = (templateId, version) => runVersionAction(version,
    () => typedMyTemplateClient.withdrawReview(templateId, version.templateVersionId),
    '已撤回审核，发布费已退回');

  const deleteVersion = (templateId, version) => runVersionAction(version,
    () => typedMyTemplateClient.deleteVersion(templateId, version.templateVersionId),
    '版本已删除');

  /**
   * 打开审核流水。先开抽屉再请求，失败只影响抽屉内部——列表不该因为一次流水请求而变空。
   * 回填前校验 templateId 是否还是当前打开的那个，避免快速连点两次时旧响应覆盖新内容。
   */
  const openReviews = async (template) => {
    setReviewDrawer({ open: true, template, loading: true, error: null, items: [] });
    try {
      const value = await typedMyTemplateClient.reviews(template.templateId);
      setReviewDrawer((current) => (current.template?.templateId === template.templateId
        ? { ...current, loading: false, items: Array.isArray(value) ? value : [] }
        : current));
    } catch (error) {
      setReviewDrawer((current) => (current.template?.templateId === template.templateId
        ? { ...current, loading: false, error: error?.message || '审核记录加载失败' }
        : current));
    }
  };

  /** 状态标签；被驳回时挂上驳回原因与退费说明。 */
  const renderStatus = (version) => {
    const [label, color] = statusLabels[version.status] || [version.status, 'default'];
    const tag = <Tag color={color}>{label}</Tag>;
    const note = rejectionNote(version);
    return note ? <Tooltip title={note}>{tag}</Tooltip> : tag;
  };

  /**
   * 按版本状态给出作者可执行的动作节点，列表行与版本抽屉共用。
   * 删除是破坏性动作，只在版本历史抽屉里给（scope='drawer'），免得在列表上一眼扫过去就点错。
   */
  const versionActionNodes = (template, version, scope) => {
    const actions = [];
    const kind = actionKind(version.status);
    const busy = busyVersionId === version.templateVersionId;
    if (kind === 'submit') {
      actions.push(<Popconfirm
        key="submit"
        title="提交审核？"
        description="提交后发布费会被冻结；审核不通过会全额退回。"
        okText="确认提交"
        cancelText="再想想"
        onConfirm={() => submitForReview(template.templateId, version)}
      >
        <Button type="link" size="small" style={{ paddingInline: 0 }} loading={busy}>提交审核</Button>
      </Popconfirm>);
    } else if (kind === 'withdraw') {
      actions.push(<Popconfirm
        key="withdraw"
        title="撤回这次提交？"
        description="版本退回草稿，提交时冻结的发布费会全额退回。"
        okText="确认撤回"
        cancelText="再想想"
        onConfirm={() => withdrawReview(template.templateId, version)}
      >
        <Button type="link" size="small" style={{ paddingInline: 0 }} loading={busy}>撤回</Button>
      </Popconfirm>);
    } else if (kind === 'newVersion') {
      actions.push(<Button key="newVersion" type="link" size="small" style={{ paddingInline: 0 }}
        onClick={() => navigate(newVersionUrl(template))}>创建新版本</Button>);
    }
    // 删除只给草稿和已驳回：已发布/已下线的版本可能已经被人克隆，不能删
    if (scope === 'drawer' && (version.status === 'draft' || version.status === 'rejected')) {
      actions.push(<Popconfirm
        key="delete"
        title="删除这个版本？"
        description="删除后无法恢复；如果这是最后一个版本，模板本身也会一并消失。"
        okText="确认删除"
        cancelText="再想想"
        onConfirm={() => deleteVersion(template.templateId, version)}
      >
        <Button type="link" size="small" danger style={{ paddingInline: 0 }} loading={busy}>删除</Button>
      </Popconfirm>);
    }
    if (version.status !== 'draft') {
      actions.push(<Button key="reviews" type="link" size="small" style={{ paddingInline: 0 }}
        onClick={() => openReviews(template)}>审核记录</Button>);
    }
    return actions;
  };

  const columns = [
    { title: '模板名称', dataIndex: 'name', key: 'name', render: (value, template) => (
      template.published
        // 只有发布过的模板在模板库里才有详情可看，草稿点过去只会 404
        ? <Link to={`/templates?templateId=${encodeURIComponent(template.templateId)}`}>{value}</Link>
        : <span>{value}</span>
    ) },
    { title: '版本', key: 'version', width: 110, render: (_, template) => (template.versionCount > 1
      ? `v${template.latest.versionNo} · 共 ${template.versionCount} 版`
      : `v${template.latest.versionNo}`) },
    { title: '状态', key: 'status', width: 100, render: (_, template) => renderStatus(template.latest) },
    { title: '克隆价格', key: 'clonePricePoints', width: 110, align: 'right',
      render: (_, template) => `${formatPoints(template.latest.clonePricePoints)} 积分` },
    { title: '克隆次数', key: 'cloneCount', width: 100, align: 'right',
      render: (_, template) => (template.cloneCount > 0 ? template.cloneCount : '-') },
    { title: '累计收益', key: 'earnedPoints', width: 110, align: 'right',
      render: (_, template) => (template.earnedPoints > 0 ? `${formatPoints(template.earnedPoints)} 积分` : '-') },
    { title: '更新时间', key: 'updatedAt', width: 180, render: (_, template) => (
      <span title={template.updatedAt}>{formatDateTime(template.updatedAt)}</span>
    ) },
    { title: '操作', key: 'actions', width: 220, render: (_, template) => (
      <Space size={12}>
        {versionActionNodes(template, template.latest, 'list')}
        <Button type="link" size="small" style={{ paddingInline: 0 }}
          onClick={() => setVersionDrawer({ open: true, templateId: template.templateId })}>版本历史</Button>
      </Space>
    ) }
  ];

  // 列宽合计要压在抽屉宽度以内，否则 antd 会把「提交时间」挤成两行
  const versionColumns = [
    { title: '版本', dataIndex: 'versionNo', key: 'versionNo', width: 70, render: (value) => `v${value}` },
    { title: '状态', key: 'status', width: 90, render: (_, version) => renderStatus(version) },
    { title: '发布费', key: 'publishFeePoints', width: 90, align: 'right',
      render: (_, version) => `${formatPoints(version.publishFeePoints)} 积分` },
    { title: '克隆价格', key: 'clonePricePoints', width: 100, align: 'right',
      render: (_, version) => `${formatPoints(version.clonePricePoints)} 积分` },
    { title: '克隆', key: 'cloneCount', width: 70, align: 'right',
      render: (_, version) => (Number(version.cloneCount || 0) > 0 ? version.cloneCount : '-') },
    { title: '收益', key: 'earnedPoints', width: 90, align: 'right',
      render: (_, version) => (Number(version.earnedPoints || 0) > 0 ? formatPoints(version.earnedPoints) : '-') },
    { title: '标签', key: 'tags', width: 120,
      render: (_, version) => (version.tags || []).map((tag) => <Tag key={tag}>{tag}</Tag>) },
    { title: '提交时间', key: 'createdAt', width: 160, render: (_, version) => (
      <span title={version.createdAt}>{formatDateTime(version.createdAt)}</span>
    ) },
    { title: '操作', key: 'actions', width: 200,
      render: (_, version) => {
        const actions = drawerTemplate
          ? versionActionNodes(drawerTemplate, version, 'drawer')
          : [];
        return actions.length > 0
          ? <Space size={12}>{actions}</Space>
          : <Typography.Text type="secondary">-</Typography.Text>;
      } }
  ];

  return <div className="mt-surface mt-page">
    <div className="mt-toolbar">
      <div className="mt-heading">
        <h1>我的模板</h1>
        <p>个人模板需要管理员审核后进入模板库。</p>
      </div>
      <div className="mt-toolbar-actions">
        <div className="mt-balance">
          {/* 外层负责在 36px 高里垂直居中，内层负责让 12px 的标签压在大号数字的基线上 */}
          <span className="mt-balance-inner">
            <span className="mt-balance-label">可用积分</span>
            <span className="mt-balance-value">{account ? formatPoints(account.availableBalance) : '--'}</span>
            {account && Number(account.heldBalance) > 0
              ? <span className="mt-balance-held">冻结 {formatPoints(account.heldBalance)}</span>
              : null}
          </span>
        </div>
        <Button icon={<ReloadOutlined />} onClick={() => { load(); loadAccount(); }}>刷新</Button>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/my-templates/new')}>发布模板</Button>
      </div>
    </div>

    {state.error && <Alert type="error" showIcon message="我的模板加载失败"
      description={state.error.message || '请稍后重试'}
      action={<Button onClick={load}>重试</Button>} style={{ marginBottom: 16 }} />}

    <div className="mt-panel">
      <div className="mt-filters">
        <Input.Search allowClear placeholder="按模板名称搜索" value={filters.keyword}
          onChange={(event) => setFilters((current) => ({ ...current, keyword: event.target.value }))}
          style={{ maxWidth: 280 }} />
        <Select value={filters.status} options={statusFilters} style={{ width: 140 }}
          onChange={(value) => setFilters((current) => ({ ...current, status: value }))} />
      </div>
      <Table
        loading={state.loading}
        rowKey="templateId"
        columns={columns}
        dataSource={visibleTemplates}
        pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
        locale={{ emptyText: items.length === 0 ? '还没有模板，先发布一个策略模板' : '没有符合条件的模板' }}
      />
    </div>

    <Drawer
      open={versionDrawer.open}
      width={1080}
      title={drawerTemplate ? `版本历史 · ${drawerTemplate.name}` : '版本历史'}
      onClose={() => setVersionDrawer({ open: false, templateId: null })}
    >
      {drawerTemplate ? <Table
        size="small"
        rowKey="templateVersionId"
        columns={versionColumns}
        dataSource={drawerTemplate.versions}
        pagination={false}
        locale={{ emptyText: '这个模板还没有版本' }}
      /> : null}
    </Drawer>

    <Drawer
      open={reviewDrawer.open}
      width={560}
      title={reviewDrawer.template ? `审核记录 · ${reviewDrawer.template.name}` : '审核记录'}
      onClose={() => setReviewDrawer((current) => ({ ...current, open: false }))}
    >
      {reviewDrawer.error && <Alert type="error" showIcon message="审核记录加载失败"
        description={reviewDrawer.error} style={{ marginBottom: 12 }} />}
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
