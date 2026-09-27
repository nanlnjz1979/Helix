import React, { useCallback, useMemo, useState } from 'react';
import { Alert, Button, Card, Input, Select, Space, Tag, Typography } from 'antd';
import { ArrowLeftOutlined, DeleteOutlined, SearchOutlined, SendOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

const MEMBER_CATEGORY_LABELS = {
  ADMIN: '管理员',
  STRATEGY_USER: '一般用户',
  QUANT_RESEARCHER: '量化研究员',
  USER: '一般用户'
};

function memberCategoryLabel(role) {
  return MEMBER_CATEGORY_LABELS[role] || role || '未分配';
}

function idempotencyKey() {
  return `points-adjustment-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

function isValidDelta(value) {
  const normalized = String(value ?? '').trim();
  if (!/^[-+]?(?:\d+(?:\.\d+)?|\.\d+)$/.test(normalized)) return false;
  return Number(normalized) !== 0;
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

  const submitAdjustment = async () => {
    const normalizedReason = reason.trim();
    if (!selectedUsers.length) {
      setNotice({ type: 'error', message: '请先选择至少一名用户' });
      return;
    }
    if (!normalizedReason) {
      setNotice({ type: 'error', message: '请输入调整理由' });
      return;
    }
    if (selectedUsers.some(user => !isValidDelta(user.delta))) {
      setNotice({ type: 'error', message: '请为每名用户输入非零积分变化量' });
      return;
    }

    setSubmitting(true);
    setNotice(null);
    try {
      await typedAdminClient.adjustPoints({
        reason: normalizedReason,
        items: selectedUsers.map(user => ({ userId: user.id, delta: user.delta.trim() }))
      }, idempotencyKey());
      setNotice({ type: 'success', message: '积分调整成功' });
      setSelectedUsers([]);
      setReason('');
      setOptions([]);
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

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 16 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>积分调整</Title>
          <Text type="secondary">搜索并选择用户，为每名用户分别发放或扣减积分。</Text>
        </div>
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/admin/overview')}>返回运营总览</Button>
      </div>

      {notice && (
        <Alert
          type={notice.type}
          showIcon
          message={notice.message}
          action={notice.retry ? <Button size="small" onClick={submitAdjustment}>重新提交</Button> : null}
        />
      )}

      <Card title="选择用户">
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
          style={{ width: '100%', maxWidth: 560 }}
          optionRender={option => {
            const user = options.find(item => (item.email || item.name) === option.value);
            return (
              <Space size="small">
                <span>{option.label}</span>
                <Tag>{memberCategoryLabel(user?.role)}</Tag>
                <Text type="secondary">{statusLabel(user?.status)}</Text>
              </Space>
            );
          }}
          options={options
            .filter(user => !selectedUsers.some(selected => selected.id === user.id))
            .map(user => ({
              value: user.email || user.name,
              label: user.email || user.name,
              title: `${user.email || user.name} · ${memberCategoryLabel(user.role)} · ${statusLabel(user.status)}`
            }))}
          notFoundContent={searchTerm.trim() ? '没有匹配的启用用户' : '输入邮箱或姓名开始搜索'}
        />
      </Card>

      <Card
        title={`已选择用户（${selectedUsers.length}）`}
        extra={<Space size="large"><Text type="secondary">发放合计：{totals.grant}</Text><Text type="secondary">扣减合计：{totals.deduct}</Text></Space>}
      >
        {selectedUsers.length === 0 ? (
          <Text type="secondary">尚未选择用户</Text>
        ) : (
          <Space direction="vertical" size="middle" style={{ width: '100%' }}>
            {selectedUsers.map(user => (
              <div key={user.id} style={{ display: 'flex', alignItems: 'center', gap: 16, flexWrap: 'wrap' }}>
                <div style={{ flex: '1 1 260px', minWidth: 220 }}>
                  <Text strong>{user.email || user.name}</Text>
                  <div><Tag>{memberCategoryLabel(user.role)}</Tag><Text type="secondary">{statusLabel(user.status)}</Text></div>
                </div>
                <Input
                  aria-label={`${user.email || user.name} 积分变化量`}
                  value={user.delta}
                  onChange={event => updateDelta(user.id, event.target.value)}
                  placeholder="例如 100 或 -20"
                  inputMode="decimal"
                  style={{ width: 220 }}
                />
                <Button
                  aria-label={`移除 ${user.email || user.name}`}
                  type="text"
                  danger
                  icon={<DeleteOutlined />}
                  onClick={() => removeSelectedUser(user.id)}
                />
              </div>
            ))}
          </Space>
        )}
      </Card>

      <Card title="提交调整">
        <Space direction="vertical" size="middle" style={{ width: '100%' }}>
          <Input.TextArea
            aria-label="调整理由"
            value={reason}
            onChange={event => setReason(event.target.value)}
            placeholder="例如：活动补发、人工纠错"
            maxLength={500}
            showCount
            autoSize={{ minRows: 3, maxRows: 6 }}
          />
          <Button
            type="primary"
            icon={<SendOutlined />}
            onClick={submitAdjustment}
            loading={submitting}
            disabled={!selectedUsers.length}
          >
            提交积分调整
          </Button>
        </Space>
      </Card>
    </Space>
  );
}
