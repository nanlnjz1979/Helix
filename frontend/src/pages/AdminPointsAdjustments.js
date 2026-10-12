import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Input, Modal, Select, Space, Tag, Typography } from 'antd';
import { ArrowLeftOutlined, DeleteOutlined, SearchOutlined, SendOutlined } from '@ant-design/icons';
import { Link, useNavigate } from 'react-router-dom';
import { typedAdminClient } from '../services/typedHelixApi';
import './AdminPointsAdjustments.css';

const { Title, Text } = Typography;

/**
 * 人员类别显示名：以服务端下发的 roleName 为准，缺失时才退回 code。
 * 前端不再维护 code→中文的映射，否则服务端改了类别名这里会不同步。
 */
function categoryLabel(user) {
  return user?.roleName || user?.role || '未分配';
}

function idempotencyKey() {
  return `points-adjustment-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

/**
 * 与后端 `PointsAdminAdjustmentItem.delta` 的 pattern 保持一致：可选负号、不允许前导零、
 * 最多 4 位小数。前端每多接受一种写法（如 `+100`、`.5`、5 位小数），用户就多走一趟
 * 「确认 → 422」的冤枉路。
 */
const DELTA_PATTERN = /^-?(0|[1-9][0-9]*)(\.[0-9]{1,4})?$/;

function isValidDelta(value) {
  const normalized = String(value ?? '').trim();
  if (!DELTA_PATTERN.test(normalized)) return false;
  return Number(normalized) !== 0;
}

/** 变化量到底哪里不对，给出能照着改的提示。 */
function deltaProblem(user) {
  const raw = String(user?.delta ?? '').trim();
  if (!raw) return '请填写积分变化量';
  if (Number(raw) === 0) return '积分变化量不能为 0';
  return `${userLabel(user)} 的变化量格式不正确（整数或最多 4 位小数，不要写 + 号）`;
}

function errorMessage(error) {
  const status = error?.response?.status;
  if (status === 403) return '没有积分调整权限';
  if (status === 422) return error?.response?.data?.message || '积分调整未通过校验';
  return error?.response?.data?.message || '积分调整暂时不可用';
}

function statusLabel(status) {
  return status === 'active' ? '启用' : '禁用';
}

/** 可用积分文案。null 表示尚未开通积分账户，要和「余额为 0」区分开。 */
function pointsLabel(user) {
  if (user?.pointsAvailable == null) return '未开通积分';
  return `可用 ${Number(user.pointsAvailable).toLocaleString('zh-CN')}`;
}

/** 积分数量按数值展示，避免 300.0000 这种尾随零（库里是 NUMERIC(20,4)）。 */
function points(value) {
  const number = Number(value);
  return Number.isFinite(number) ? number.toLocaleString('zh-CN') : String(value ?? '--');
}

/** 后台列表里的时间统一按本地时区展示。 */
function formatTime(value) {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return String(value);
  return date.toLocaleString('zh-CN', { hour12: false });
}

/** 用户标识，用于提示语。 */
function userLabel(user) {
  return user?.email || user?.name || user?.id;
}

/**
 * 积分调整：选人 → 逐人填变化量 → 填理由 → 提交。
 *
 * <p>提交按钮始终可点：缺什么由点击后统一校验并在按钮旁说明，而不是无声禁用——
 * 否则用户只看到一个灰按钮，不知道还差哪一步。校验通过后先弹确认框复核人数与合计，
 * 再真正提交。</p>
 */
export default function AdminPointsAdjustments() {
  const navigate = useNavigate();
  const [searchTerm, setSearchTerm] = useState('');
  const [options, setOptions] = useState([]);
  const [dropdownOpen, setDropdownOpen] = useState(false);
  const [selectedUsers, setSelectedUsers] = useState([]);
  const [reason, setReason] = useState('');
  const [notice, setNotice] = useState(null);
  const [searching, setSearching] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  // 点过提交之后才显示缺项提示，避免刚进页面就飘一行「请先选择用户」
  const [attempted, setAttempted] = useState(false);
  const [history, setHistory] = useState([]);
  const [historyLoading, setHistoryLoading] = useState(false);

  const searchUsers = useCallback(async (value) => {
    const q = value.trim();
    setSearchTerm(value);
    setDropdownOpen(true);
    if (!q) {
      setOptions([]);
      return;
    }

    setSearching(true);
    try {
      const response = await typedAdminClient.listUsers({ q, status: 'active', pageSize: 20 });
      setOptions(response?.items || []);
    } catch (error) {
      setOptions([]);
      setNotice({ type: 'error', message: errorMessage(error) });
    } finally {
      setSearching(false);
    }
  }, []);

  const loadHistory = useCallback(async () => {
    setHistoryLoading(true);
    try {
      const page = await typedAdminClient.listPointsAdjustments(20);
      setHistory(page?.items || []);
    } catch (error) {
      // 历史拉不到不影响调整主流程，静默降级为空列表
      setHistory([]);
    } finally {
      setHistoryLoading(false);
    }
  }, []);

  useEffect(() => { loadHistory(); }, [loadHistory]);

  const addSelectedUser = useCallback((userKey) => {
    const user = options.find(item => (item.email || item.name) === userKey);
    if (!user) return;
    setSelectedUsers(current => current.some(item => item.id === user.id)
      ? current
      : [...current, { ...user, delta: '' }]);
    setSearchTerm('');
    setDropdownOpen(false);
  }, [options]);

  const removeSelectedUser = (userId) => {
    setSelectedUsers(current => current.filter(user => user.id !== userId));
  };

  const updateDelta = (userId, delta) => {
    setSelectedUsers(current => current.map(user => user.id === userId ? { ...user, delta } : user));
  };

  const totals = useMemo(() => selectedUsers.reduce((summary, user) => {
    const delta = Number(user.delta);
    if (!Number.isFinite(delta)) return summary;
    if (delta > 0) summary.grant += delta;
    if (delta < 0) summary.deduct += Math.abs(delta);
    return summary;
  }, { grant: 0, deduct: 0 }), [selectedUsers]);

  /** 还缺什么；空串表示可以提交。 */
  const validationHint = useMemo(() => {
    if (!selectedUsers.length) return '请先选择至少一名用户';
    const badDelta = selectedUsers.find(user => !isValidDelta(user.delta));
    if (badDelta) return deltaProblem(badDelta);
    // 先在本地拦住超额扣减：否则要等提交后才被服务端 422 挡回来
    const overDeducted = selectedUsers.find(user => {
      const delta = Number(user.delta);
      if (!Number.isFinite(delta) || delta >= 0) return false;
      if (user.pointsAvailable == null) return false;
      return Math.abs(delta) > Number(user.pointsAvailable);
    });
    if (overDeducted) {
      return `${userLabel(overDeducted)} 的扣减超过可用积分（${pointsLabel(overDeducted)}）`;
    }
    if (!reason.trim()) return '请填写调整理由';
    return '';
  }, [selectedUsers, reason]);

  /** 真正发请求；确认框与失败后的「重新提交」都复用它。 */
  const submitAdjustment = async () => {
    setSubmitting(true);
    setNotice(null);
    try {
      const batch = await typedAdminClient.adjustPoints({
        reason: reason.trim(),
        items: selectedUsers.map(user => ({ userId: user.id, delta: user.delta.trim() }))
      }, idempotencyKey());
      setNotice({ type: 'success', message: '积分调整成功', items: batch?.items || [] });
      setSelectedUsers([]);
      setReason('');
      setOptions([]);
      setAttempted(false);
      await loadHistory();
    } catch (error) {
      setNotice({
        type: 'error',
        message: errorMessage(error),
        retry: true
      });
    } finally {
      setSubmitting(false);
    }
  };

  const requestSubmit = () => {
    if (validationHint) {
      setAttempted(true);
      return;
    }
    setAttempted(false);
    Modal.confirm({
      title: '确认提交积分调整？',
      content: (
        <div>
          <p style={{ marginBottom: 6 }}>
            共 {selectedUsers.length} 名用户：发放 +{totals.grant}，扣减 -{totals.deduct}。
          </p>
          <p style={{ marginBottom: 6 }}>
            {selectedUsers.map(user => `${userLabel(user)}（${pointsLabel(user)}）`).join('、')}
          </p>
          <p style={{ margin: 0 }}>理由：{reason.trim()}</p>
        </div>
      ),
      okText: '确认提交',
      cancelText: '取消',
      onOk: submitAdjustment
    });
  };

  return (
    <div className="admin-points-adjust">
      <div className="apa-header">
        <div>
          <Title level={3}>积分调整</Title>
          <Text type="secondary">搜索并选择用户，为每名用户分别发放或扣减积分。</Text>
        </div>
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/admin/overview')}>返回运营总览</Button>
      </div>

      {notice && (
        <Alert
          type={notice.type}
          showIcon
          message={notice.message}
          description={notice.type === 'success' ? (
            <>
              {notice.items?.length ? (
                <ul style={{ margin: '0 0 8px', paddingInlineStart: 20 }}>
                  {notice.items.map(item => (
                    <li key={item.userId}>
                      {item.userId}：{item.balanceAfter == null
                        ? '已调整'
                        : `${Number(item.balanceAfter) - Number(item.delta)} → ${item.balanceAfter}`}
                    </li>
                  ))}
                </ul>
              ) : null}
              <Link to="/admin/audit-logs">在审计日志中查看本次调整</Link>
            </>
          ) : null}
          action={notice.retry ? <Button size="small" onClick={submitAdjustment}>重新提交</Button> : null}
        />
      )}

      <div className="apa-grid">
        <div className="apa-main">
          <Card title="选择用户" style={{ marginBottom: 16 }}>
            <Select
              aria-label="搜索用户"
              showSearch
              allowClear
              value={null}
              open={dropdownOpen}
              onOpenChange={setDropdownOpen}
              filterOption={false}
              searchValue={searchTerm}
              onSearch={searchUsers}
              onChange={addSelectedUser}
              loading={searching}
              placeholder="按邮箱或姓名搜索"
              suffixIcon={<SearchOutlined />}
              style={{ width: '100%' }}
              optionRender={option => {
                const user = options.find(item => (item.email || item.name) === option.value);
                return (
                  <Space size="small">
                    <span>{option.label}</span>
                    <Tag>{categoryLabel(user)}</Tag>
                    <Text type="secondary">{statusLabel(user?.status)}</Text>
                    <Text type="secondary">{pointsLabel(user)}</Text>
                  </Space>
                );
              }}
              options={options
                .filter(user => !selectedUsers.some(selected => selected.id === user.id))
                .map(user => ({
                  value: user.email || user.name,
                  label: user.email || user.name,
                  title: `${user.email || user.name} · ${categoryLabel(user)} · ${statusLabel(user.status)}`
                }))}
              notFoundContent={searchTerm.trim() ? '没有匹配的启用用户' : '输入邮箱或姓名开始搜索'}
            />
          </Card>

          <Card title={`已选择用户（${selectedUsers.length}）`}>
            {selectedUsers.length === 0 ? (
              <Text type="secondary">还没有选择用户，在上方搜索框里挑一个吧。</Text>
            ) : (
              selectedUsers.map(user => (
                <div className="apa-row" key={user.id}>
                  <div className="apa-row-main">
                    <Text strong>{user.email || user.name}</Text>
                    <div className="apa-row-tags">
                      <Tag>{categoryLabel(user)}</Tag>
                      <Text type="secondary">{statusLabel(user.status)}</Text>
                      <Text type="secondary">{pointsLabel(user)}</Text>
                    </div>
                  </div>
                  <Input
                    aria-label={`${user.email || user.name} 积分变化量`}
                    value={user.delta}
                    onChange={event => updateDelta(user.id, event.target.value)}
                    placeholder="例如 100 或 -20"
                    inputMode="decimal"
                    style={{ width: 200 }}
                  />
                  <Button
                    aria-label={`移除 ${user.email || user.name}`}
                    type="text"
                    danger
                    icon={<DeleteOutlined />}
                    onClick={() => removeSelectedUser(user.id)}
                  />
                </div>
              ))
            )}
          </Card>

          <Card
            title="最近调整"
            style={{ marginTop: 16 }}
            extra={<Button size="small" onClick={loadHistory} loading={historyLoading}>刷新</Button>}
          >
            {history.length === 0 ? (
              <Text type="secondary">{historyLoading ? '加载中…' : '暂无调整记录'}</Text>
            ) : (
              history.map(batch => (
                <div className="apa-history-row" key={batch.id}>
                  <div className="apa-history-main">
                    <Text>{batch.reason}</Text>
                    <Text type="secondary" style={{ fontSize: 12 }}>{formatTime(batch.createdAt)}</Text>
                  </div>
                  <Text type="secondary">{batch.itemCount} 人</Text>
                  <Text type="secondary">发放 +{points(batch.grantTotal)}</Text>
                  <Text type="secondary">扣减 -{points(batch.deductTotal)}</Text>
                </div>
              ))
            )}
          </Card>
        </div>

        <aside className="apa-side">
          <Card title="本次调整">
            {/* aria-label 让「标签+数值」可被一次性读出，也让测试不必依赖相邻节点 */}
            <dl className="apa-summary">
              <div>
                <dt>用户数</dt>
                <dd aria-label={`用户数 ${selectedUsers.length}`}>{selectedUsers.length}</dd>
              </div>
              <div>
                <dt>发放合计</dt>
                <dd aria-label={`发放合计 ${totals.grant}`}>{totals.grant}</dd>
              </div>
              <div>
                <dt>扣减合计</dt>
                <dd aria-label={`扣减合计 ${totals.deduct}`}>{totals.deduct}</dd>
              </div>
            </dl>

            <div style={{ marginTop: 16 }}>
              <label className="apa-field-label" htmlFor="apa-reason">调整理由</label>
              <Input.TextArea
                id="apa-reason"
                value={reason}
                onChange={event => setReason(event.target.value)}
                placeholder="例如：活动补发、人工纠错"
                maxLength={500}
                showCount
                autoSize={{ minRows: 3, maxRows: 6 }}
              />
            </div>

            <div style={{ marginTop: 16 }}>
              {attempted && validationHint ? (
                <Text type="danger" role="alert" style={{ display: 'block', marginBottom: 8 }}>
                  {validationHint}
                </Text>
              ) : null}
              <Button
                type="primary"
                icon={<SendOutlined />}
                onClick={requestSubmit}
                loading={submitting}
                block
              >
                提交积分调整
              </Button>
            </div>
          </Card>
        </aside>
      </div>
    </div>
  );
}
