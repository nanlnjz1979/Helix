import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, AutoComplete, Button, Card, DatePicker, Empty, Popover, Space, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { ReloadOutlined, SearchOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { useSearchParams } from 'react-router-dom';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;
const { RangePicker } = DatePicker;

// 每页条数：与积分流水保持一致（后端 limit 上限 100，这里取小值减少翻页疲劳）
const PAGE_SIZE = 10;

// 动作码 → 中文。后端有一部分是动态拼接的（例如 "DATASET_" + 状态），
// 所以这里只覆盖已知取值：未知码原样显示，原始码始终保留在悬浮提示里，不丢信息。
const ACTION_LABELS = {
  STRATEGY_DELETED: '删除策略',
  DATASET_REGISTERED: '登记数据集',
  DATASET_READY: '数据集就绪',
  DATASET_WITHDRAWN: '撤回数据集',
  DATASET_BLOCKED: '封禁数据集',
  TEMPLATE_APPROVE: '模板审核通过',
  TEMPLATE_REJECT: '模板审核驳回',
  TEMPLATE_OFFLINE: '模板下线',
  POINTS_ADJUST: '调整积分',
  ADMIN_POINTS_ADJUST: '管理员调整积分',
  ADMIN_CATEGORY_POLICY_PUBLISH: '发布类别策略',
  ADMIN_USER_STATUS_CHANGED: '修改用户状态',
  ADMIN_USER_SESSIONS_REVOKED: '撤销用户会话',
  ADMIN_USER_PASSWORD_RESET_REQUESTED: '发起用户密码重置',
  ADMIN_USER_MFA_RESET: '重置用户 MFA',
  ADMIN_MFA_RESET: '重置 MFA',
  ADMIN_PASSWORD_RESET: '发起密码重置'
};

const RESOURCE_TYPE_LABELS = {
  strategy: '策略',
  template: '模板',
  template_version: '模板版本',
  dataset: '数据集',
  dataset_version: '数据集版本',
  points_account: '积分账户',
  user: '用户',
  category: '类别'
};

const OUTCOME_LABELS = { SUCCESS: '成功', FAILED: '失败', DENIED: '拒绝' };
const OUTCOME_COLORS = { SUCCESS: 'green', FAILED: 'red', DENIED: 'orange' };

// 筛选项仍提交原始码（后端按码匹配），下拉里带上中文方便认；也允许直接手敲
const ACTION_OPTIONS = Object.entries(ACTION_LABELS).map(([code, label]) => ({ value: code, label: `${label} · ${code}` }));
const RESOURCE_TYPE_OPTIONS = Object.entries(RESOURCE_TYPE_LABELS).map(([code, label]) => ({ value: code, label: `${label} · ${code}` }));

// 单元格统一单行截断；完整值放 title，避免长 id / 长理由把行撑成两行
const CLAMP = { display: 'block', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' };
const MUTED = { opacity: 0.45 };
const MONO = { fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace', fontSize: 12 };

function formatDateTime(value) {
  if (!value) return '--';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return String(value);
  const pad = (part) => String(part).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

function actionLabel(code) {
  return ACTION_LABELS[code] || code || '--';
}

function resourceTypeLabel(type) {
  if (!type) return '--';
  return RESOURCE_TYPE_LABELS[type] || RESOURCE_TYPE_LABELS[String(type).toLowerCase()] || type;
}

/** 前后摘要：解析成单行「键: 值」，悬浮展开完整 JSON；空对象显示为 -- 而不是 {}。 */
function JsonSummary({ value }) {
  const text = typeof value === 'string' ? value.trim() : '';
  if (!text || text === '{}') return <span style={MUTED}>--</span>;

  let parsed = null;
  try {
    parsed = JSON.parse(text);
  } catch (error) {
    parsed = null;
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return <span style={CLAMP} title={text}>{text}</span>;
  }

  const entries = Object.entries(parsed);
  if (!entries.length) return <span style={MUTED}>--</span>;

  const inline = entries
    .map(([key, item]) => `${key}: ${item !== null && typeof item === 'object' ? JSON.stringify(item) : String(item)}`)
    .join(' · ');

  return (
    <Popover placement="left" content={<pre style={{ margin: 0, maxHeight: 320, maxWidth: 420, overflow: 'auto', ...MONO }}>{JSON.stringify(parsed, null, 2)}</pre>}>
      <span style={{ ...CLAMP, cursor: 'help' }}>{inline}</span>
    </Popover>
  );
}

export default function AdminAuditLogs() {
  // 筛选条件与页码都放在 URL 上：刷新或分享链接后仍是同一个视图
  const [searchParams, setSearchParams] = useSearchParams();
  const appliedFilters = useMemo(() => ({
    action: searchParams.get('action') || '',
    resourceType: searchParams.get('resourceType') || '',
    from: searchParams.get('from') || '',
    to: searchParams.get('to') || ''
  }), [searchParams]);
  const page = Math.max(1, Number(searchParams.get('page')) || 1);
  const offset = (page - 1) * PAGE_SIZE;

  const [draft, setDraft] = useState(() => ({
    action: appliedFilters.action,
    resourceType: appliedFilters.resourceType,
    range: appliedFilters.from && appliedFilters.to ? [dayjs(appliedFilters.from), dayjs(appliedFilters.to)] : null
  }));
  const [state, setState] = useState({ loading: true, data: null, error: null });

  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      setState({
        loading: false,
        data: await typedAdminClient.getAuditLogs({
          limit: PAGE_SIZE,
          offset,
          action: appliedFilters.action,
          resourceType: appliedFilters.resourceType,
          from: appliedFilters.from || undefined,
          to: appliedFilters.to || undefined
        }),
        error: null
      });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, [appliedFilters, offset]);

  useEffect(() => { load(); }, [load]);

  if (state.loading && !state.data) return <div aria-live="polite">正在加载审计日志</div>;
  if (state.error?.response?.status === 403) {
    return <Alert type="error" showIcon message="没有审计日志权限" description="请联系系统管理员开通 ADMIN_AUDIT_READ 权限。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (state.error && !state.data) {
    return <Alert type="error" showIcon message="审计日志暂时不可用" description="审计服务未返回数据，请稍后重试。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!state.data) return <Empty description="暂无审计数据" />;

  const columns = [
    {
      title: '时间', dataIndex: 'occurredAt', key: 'occurredAt', width: 150,
      render: value => (value ? <span title={value}>{formatDateTime(value)}</span> : <span style={MUTED}>--</span>)
    },
    {
      title: '操作者', dataIndex: 'actorName', key: 'actorName', width: 150,
      render: (value, record) => {
        const id = record.actorId;
        if (!value && !id) return <span style={MUTED}>--</span>;
        // 显示可读名（用户名，缺失时后端回退到邮箱）；原始 id 放 title，账号已删时退回显示 id
        return <span style={CLAMP} title={value && id ? `${value}（${id}）` : (value || id)}>{value || id}</span>;
      }
    },
    {
      title: '动作', dataIndex: 'action', key: 'action', width: 118,
      render: value => <span style={CLAMP} title={value}>{actionLabel(value)}</span>
    },
    {
      title: '资源', key: 'resource', width: 176,
      render: (_, record) => (
        <span style={CLAMP} title={record.resourceId ? `${record.resourceType} / ${record.resourceId}` : record.resourceType}>
          {resourceTypeLabel(record.resourceType)}
          {record.resourceId ? <Text type="secondary"> / {record.resourceId}</Text> : null}
        </span>
      )
    },
    {
      title: '结果', dataIndex: 'outcome', key: 'outcome', width: 76,
      render: value => <Tag color={OUTCOME_COLORS[value] || 'default'}>{OUTCOME_LABELS[value] || value}</Tag>
    },
    {
      title: '理由', dataIndex: 'reason', key: 'reason', width: 148,
      render: value => (value ? <span style={CLAMP} title={value}>{value}</span> : <span style={MUTED}>--</span>)
    },
    { title: '前摘要', dataIndex: 'beforeSummary', key: 'beforeSummary', width: 168, render: value => <JsonSummary value={value} /> },
    { title: '后摘要', dataIndex: 'afterSummary', key: 'afterSummary', width: 168, render: value => <JsonSummary value={value} /> },
    {
      title: '链路', dataIndex: 'traceId', key: 'traceId', width: 118,
      render: value => (value ? (
        <Popover placement="left" content={<Text copyable style={MONO}>{value}</Text>}>
          <span style={{ ...CLAMP, ...MONO, cursor: 'help' }}>{value}</span>
        </Popover>
      ) : <span style={MUTED}>--</span>)
    }
  ];

  const items = state.data.items || [];
  const total = state.data.total ?? items.length;
  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  const submitFilters = () => {
    const next = {};
    if (draft.action.trim()) next.action = draft.action.trim();
    if (draft.resourceType.trim()) next.resourceType = draft.resourceType.trim();
    if (draft.range?.[0]) next.from = draft.range[0].toISOString();
    if (draft.range?.[1]) next.to = draft.range[1].toISOString();
    // 不带 page：改条件后回到第 1 页
    setSearchParams(next);
  };

  const resetFilters = () => {
    setDraft({ action: '', resourceType: '', range: null });
    setSearchParams({});
  };

  const goToPage = (nextPage) => {
    const next = Object.fromEntries(searchParams);
    if (nextPage <= 1) {
      delete next.page;
    } else {
      next.page = String(nextPage);
    }
    setSearchParams(next);
  };

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div><Title level={3} style={{ margin: 0 }}>审计日志</Title><Text type="secondary">只读记录操作者、资源、理由、前后摘要和结果</Text></div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>
      <Card>
        <Space wrap>
          <label htmlFor="audit-action">动作</label>
          <AutoComplete
            id="audit-action"
            style={{ width: 240 }}
            popupMatchSelectWidth={false}
            placeholder="全部动作"
            allowClear
            value={draft.action}
            options={ACTION_OPTIONS}
            onChange={value => setDraft(previous => ({ ...previous, action: value || '' }))}
          />
          <label htmlFor="audit-resource">资源类型</label>
          <AutoComplete
            id="audit-resource"
            style={{ width: 220 }}
            popupMatchSelectWidth={false}
            placeholder="全部资源类型"
            allowClear
            value={draft.resourceType}
            options={RESOURCE_TYPE_OPTIONS}
            onChange={value => setDraft(previous => ({ ...previous, resourceType: value || '' }))}
          />
          <label htmlFor="audit-range">时间范围</label>
          <RangePicker
            id="audit-range"
            showTime={{ format: 'HH:mm' }}
            format="YYYY-MM-DD HH:mm"
            value={draft.range}
            onChange={range => setDraft(previous => ({ ...previous, range }))}
          />
          <Button type="primary" icon={<SearchOutlined />} onClick={submitFilters}>筛选</Button>
          <Button onClick={resetFilters}>清空条件</Button>
        </Space>
      </Card>
      <Card title={`共 ${total} 条`}>
        <Table
          rowKey="id"
          size="small"
          tableLayout="fixed"
          scroll={{ x: 1260 }}
          pagination={false}
          dataSource={items}
          columns={columns}
          locale={{ emptyText: '当前没有审计记录' }}
        />
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, marginTop: 12 }}>
          <Text type="secondary">第 {page} / {totalPages} 页 · 每页 {PAGE_SIZE} 条</Text>
          <Space>
            <Button disabled={page <= 1 || state.loading} onClick={() => goToPage(page - 1)}>上一页</Button>
            <Button disabled={page >= totalPages || state.loading} onClick={() => goToPage(page + 1)}>下一页</Button>
          </Space>
        </div>
      </Card>
    </Space>
  );
}
