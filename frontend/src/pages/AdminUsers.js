import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, Button, Card, Descriptions, Input, Modal, Popover, Select, Space, Switch, Tag, Typography, message } from 'antd';
import Table from '../components/SkeletonTable';
import {
  LeftOutlined, LockOutlined, ReloadOutlined, RightOutlined, SearchOutlined, UnlockOutlined
} from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

const initialQuery = { q: '', status: undefined, role: undefined, mfa: undefined, cursor: undefined, pageSize: 20 };

/**
 * 人员类别显示名：以服务端下发的 roleName 为准，缺失时才退回 code。
 * 前端不再维护 code→中文的映射，否则服务端改了类别名这里会不同步。
 */
export function memberCategoryLabel(user) {
  if (!user) return '未分配';
  return user.roleName || user.role || '未分配';
}

function errorMessage(error) {
  const status = error?.response?.status;
  if (status === 403) return '没有用户管理权限';
  if (status === 404) return '用户不存在';
  if (status === 409) return '该管理员账号受保护，操作未执行';
  return '用户管理暂时不可用';
}

function formatDate(value) {
  return value ? new Date(value).toLocaleString() : '暂无';
}

function formatTableDate(value) {
  if (!value) return '暂无';
  return new Intl.DateTimeFormat('zh-CN', {
    year: 'numeric', month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
  }).format(new Date(value));
}

// 表头整行居中：antd 的 align 会连表体一起对齐，这里只让标题居中，不影响单元格内容。
const centerTitle = (label) => <span style={{ display: 'block', textAlign: 'center' }}>{label}</span>;

export default function AdminUsers() {
  const [query, setQuery] = useState(initialQuery);
  const [draftQuery, setDraftQuery] = useState('');
  const [users, setUsers] = useState([]);
  const [page, setPage] = useState({ nextCursor: null, hasNext: false });
  const [pageNumber, setPageNumber] = useState(1);
  const [cursorHistory, setCursorHistory] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [detail, setDetail] = useState(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [action, setAction] = useState(null);
  const [reason, setReason] = useState('');
  const [actionLoading, setActionLoading] = useState(false);
  const [emailPreview, setEmailPreview] = useState(null);
  // 双击邮箱弹出的浮层：鼠标从触发处移向浮层时会短暂离开，留个缓冲再收起
  const emailCloseTimer = useRef(null);
  const cancelEmailClose = () => {
    if (emailCloseTimer.current) {
      clearTimeout(emailCloseTimer.current);
      emailCloseTimer.current = null;
    }
  };
  const closeEmailPreviewSoon = () => {
    cancelEmailClose();
    emailCloseTimer.current = setTimeout(() => setEmailPreview(null), 120);
  };

  const loadUsers = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await typedAdminClient.listUsers(query);
      setUsers(response?.items || []);
      setPage(response?.page || { nextCursor: null, hasNext: false });
    } catch (requestError) {
      setUsers([]);
      setPage({ nextCursor: null, hasNext: false });
      setError(requestError);
    } finally {
      setLoading(false);
    }
  }, [query]);

  useEffect(() => {
    loadUsers();
  }, [loadUsers]);

  const resetPagination = (update) => {
    setPageNumber(1);
    setCursorHistory([]);
    setQuery(current => ({ ...current, ...update, cursor: undefined }));
  };

  const goToNextPage = () => {
    if (!page.hasNext || !page.nextCursor || loading) return;
    setCursorHistory(current => [...current, page.nextCursor]);
    setPageNumber(current => current + 1);
    setQuery(current => ({ ...current, cursor: page.nextCursor }));
  };

  const goToPreviousPage = () => {
    if (pageNumber <= 1 || loading) return;
    const previousCursor = pageNumber === 2 ? undefined : cursorHistory[pageNumber - 3];
    setCursorHistory(current => current.slice(0, Math.max(0, pageNumber - 2)));
    setPageNumber(current => current - 1);
    setQuery(current => ({ ...current, cursor: previousCursor }));
  };

  const showDetail = async (user) => {
    setDetailLoading(true);
    try {
      setDetail(await typedAdminClient.getUser(user.id));
    } catch (requestError) {
      message.error(errorMessage(requestError));
    } finally {
      setDetailLoading(false);
    }
  };

  const openAction = (type, user, nextStatus) => {
    setAction({ type, user, nextStatus });
    setReason('');
  };

  const closeAction = () => {
    if (!actionLoading) {
      setAction(null);
      setReason('');
    }
  };

  const runAction = async () => {
    const normalizedReason = reason.trim();
    if (!normalizedReason) {
      message.error('请输入操作理由');
      return;
    }
    setActionLoading(true);
    try {
      if (action.type === 'status') {
        await typedAdminClient.changeUserStatus(action.user.id, {
          status: action.nextStatus,
          reason: normalizedReason
        });
        message.success(action.nextStatus === 'active' ? '用户已启用' : '用户已禁用');
      } else if (action.type === 'sessions') {
        const result = await typedAdminClient.revokeUserSessions(action.user.id, normalizedReason);
        message.success(`已撤销 ${result.revokedCount} 个活跃会话`);
      } else if (action.type === 'mfa') {
        await typedAdminClient.resetUserMfa(action.user.id, normalizedReason);
        message.success('MFA 重置请求已受理');
      } else {
        await typedAdminClient.requestUserPasswordReset(action.user.id, normalizedReason);
        message.success('密码重置请求已受理');
      }
      setAction(null);
      setReason('');
      await loadUsers();
    } catch (requestError) {
      message.error(errorMessage(requestError));
    } finally {
      setActionLoading(false);
    }
  };

  const columns = [
    {
      title: centerTitle('邮箱'), dataIndex: 'email', key: 'email', ellipsis: true,
      // 列表只显示邮箱（超长省略），列宽保持现状；双击弹浮层看完整地址
      render: (value, record) => (
        <Popover
          open={emailPreview === record.id}
          placement="topLeft"
          content={
            <span
              style={{ display: 'inline-block', maxWidth: 320, wordBreak: 'break-all', userSelect: 'text' }}
              onMouseEnter={cancelEmailClose}
              onMouseLeave={closeEmailPreviewSoon}
            >{value}</span>
          }
        >
          <span
            style={{ display: 'block', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}
            onDoubleClick={() => { cancelEmailClose(); setEmailPreview(record.id); }}
            onMouseLeave={closeEmailPreviewSoon}
          >
            <Text strong>{value}</Text>
          </span>
        </Popover>
      )
    },
    {
      title: centerTitle('状态'), dataIndex: 'status', key: 'status', width: 64, align: 'center',
      render: value => <Tag color={value === 'active' ? 'green' : 'default'}>{value === 'active' ? '启用' : '禁用'}</Tag>
    },
    {
      title: centerTitle('人员类别'), dataIndex: 'role', key: 'role', width: 96, align: 'center',
      // 管理员仍然用金色标签区分，名称统一取服务端下发的 roleName
      render: (value, record) => <Tag color={value === 'ADMIN' ? 'gold' : undefined}>{memberCategoryLabel(record)}</Tag>
    },
    {
      title: centerTitle('可用积分'), dataIndex: 'pointsAvailable', key: 'pointsAvailable', width: 88, align: 'right',
      // null 表示尚未开通积分账户，和余额为 0 不是一回事
      render: value => (value == null
        ? <Text type="secondary">未开通</Text>
        : Number(value).toLocaleString('zh-CN'))
    },
    {
      title: centerTitle('MFA'), dataIndex: 'mfaEnabled', key: 'mfaEnabled', width: 76, align: 'center',
      render: value => <Tag color={value ? 'green' : 'default'}>{value ? '已启用' : '未启用'}</Tag>
    },
    { title: centerTitle('活跃会话'), dataIndex: 'activeSessionCount', key: 'activeSessionCount', width: 72, align: 'center' },
    {
      title: centerTitle('登录次数'), dataIndex: 'loginCount', key: 'loginCount', width: 88, align: 'center',
      // 累计登录次数：注册与令牌刷新不计入，老用户从 0 开始
      render: value => Number(value ?? 0).toLocaleString('zh-CN')
    },
    {
      title: centerTitle('创建时间'), dataIndex: 'createdAt', key: 'createdAt', width: 130,
      render: value => <span className="admin-users-date">{formatTableDate(value)}</span>
    },
    {
      title: centerTitle('最后登录'), dataIndex: 'lastActiveAt', key: 'lastActiveAt', width: 130,
      render: value => <span className="admin-users-date">{formatTableDate(value)}</span>
    },
    {
      title: centerTitle('操作'), key: 'actions', width: 400,
      render: (_, record) => (
        <Space role="group" aria-label="用户操作">
          <Button size="small" onClick={() => showDetail(record)}>查看详情</Button>
          <Button size="small" onClick={() => openAction('sessions', record)}>撤销会话</Button>
          <Button size="small" onClick={() => openAction('password', record)}>发起密码重置</Button>
          <Button size="small" onClick={() => openAction('mfa', record)}>重置 MFA</Button>
          <Switch
            aria-label={`${record.email} 状态`}
            checked={record.status === 'active'}
            checkedChildren={<UnlockOutlined />}
            unCheckedChildren={<LockOutlined />}
            onChange={checked => openAction('status', record, checked ? 'active' : 'disabled')}
          />
        </Space>
      )
    }
  ];

  return (
    <div>
      <Space align="center" style={{ marginBottom: 16 }}>
        <Title level={4} style={{ margin: 0 }}>用户管理</Title>
        <Button icon={<ReloadOutlined />} onClick={loadUsers} loading={loading}>刷新</Button>
      </Space>

      <Card size="small" style={{ marginBottom: 16 }}>
        <Space wrap>
          <Input.Search
            allowClear
            value={draftQuery}
            onChange={event => setDraftQuery(event.target.value)}
            onSearch={value => resetPagination({ q: value.trim() })}
            placeholder="搜索邮箱或用户 ID"
            enterButton={<><SearchOutlined /> 搜索</>}
            style={{ width: 280 }}
          />
          <Select
            allowClear
            placeholder="状态"
            value={query.status}
            onChange={value => resetPagination({ status: value })}
            options={[{ value: 'active', label: '启用' }, { value: 'disabled', label: '禁用' }]}
            style={{ width: 120 }}
          />
          <Select
            allowClear
            placeholder="人员类别"
            value={query.role}
            onChange={value => resetPagination({ role: value })}
            options={[
              { value: 'ADMIN', label: '管理员' },
              { value: 'STRATEGY_USER', label: '一般用户' },
              { value: 'QUANT_RESEARCHER', label: '量化研究员' }
            ]}
            style={{ width: 130 }}
          />
          <Select
            allowClear
            placeholder="MFA"
            value={query.mfa}
            onChange={value => resetPagination({ mfa: value })}
            options={[{ value: 'enabled', label: 'MFA 已启用' }, { value: 'disabled', label: 'MFA 未启用' }]}
            style={{ width: 150 }}
          />
          <Button onClick={() => { setDraftQuery(''); resetPagination(initialQuery); }}>重置筛选</Button>
        </Space>
      </Card>

      {error && (
        <Alert
          type="error"
          showIcon
          message={errorMessage(error)}
          action={<Button size="small" onClick={loadUsers}>重试</Button>}
          style={{ marginBottom: 16 }}
        />
      )}

      <Table
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={users}
        pagination={false}
        scroll={{ x: 1350 }}
        locale={{ emptyText: error ? '暂无用户数据' : '暂无用户' }}
      />
      <Space align="center" style={{ display: 'flex', justifyContent: 'flex-end', marginTop: 16 }}>
        <Text type="secondary">第 {pageNumber} 页 · 每页 {query.pageSize} 条</Text>
        <Button
          icon={<LeftOutlined />}
          disabled={pageNumber === 1 || loading}
          onClick={goToPreviousPage}
        >上一页</Button>
        <Button
          icon={<RightOutlined />}
          disabled={!page.hasNext || loading}
          onClick={goToNextPage}
        >下一页</Button>
      </Space>

      <Modal
        open={Boolean(action)}
        title={action?.type === 'status' ? (action.nextStatus === 'active' ? '启用用户' : '禁用用户') : action?.type === 'sessions' ? '撤销全部活跃会话' : action?.type === 'mfa' ? '重置 MFA' : '发起密码重置'}
        onCancel={closeAction}
        onOk={runAction}
        okText="确认"
        cancelText="取消"
        confirmLoading={actionLoading}
      >
        <Text type="secondary">{action?.user?.email}</Text>
        <Input.TextArea
          autoFocus
          value={reason}
          onChange={event => setReason(event.target.value)}
          placeholder="操作理由"
          maxLength={500}
          showCount
          rows={4}
          style={{ marginTop: 12 }}
        />
      </Modal>

      <Modal
        open={Boolean(detail)}
        title="用户详情"
        onCancel={() => setDetail(null)}
        footer={<Button onClick={() => setDetail(null)}>关闭</Button>}
        confirmLoading={detailLoading}
      >
        {detail && <>
          <Descriptions column={1} size="small" bordered>
            <Descriptions.Item label="邮箱">{detail.email}</Descriptions.Item>
            <Descriptions.Item label="用户 ID">{detail.id}</Descriptions.Item>
            <Descriptions.Item label="状态">{detail.status === 'active' ? '启用' : '禁用'}</Descriptions.Item>
            <Descriptions.Item label="人员类别">{memberCategoryLabel(detail)}</Descriptions.Item>
            <Descriptions.Item label="MFA">{detail.mfaEnabled ? '已启用' : '未启用'}</Descriptions.Item>
            <Descriptions.Item label="活跃会话">{detail.activeSessionCount}</Descriptions.Item>
            <Descriptions.Item label="登录次数">{detail.loginCount ?? 0}</Descriptions.Item>
            <Descriptions.Item label="最后登录">{formatDate(detail.lastActiveAt)}</Descriptions.Item>
            <Descriptions.Item label="设备">{detail.devices?.length || 0}</Descriptions.Item>
          </Descriptions>
          <Typography.Title level={5}>最近审计</Typography.Title>
          {detail.recentAudits?.length ? detail.recentAudits.map((item, index) => (
            <div key={`${item.action}-${index}`} style={{ marginBottom: 8 }}>
              <Text>{item.action}</Text><Text type="secondary"> · {item.outcome} · {formatDate(item.occurredAt)}</Text>
            </div>
          )) : <Text type="secondary">暂无审计记录</Text>}
        </>}
      </Modal>
    </div>
  );
}
