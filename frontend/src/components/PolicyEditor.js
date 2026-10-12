import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Descriptions, Empty, Form, Input, InputNumber, Modal, Space, Table, Tag, Typography, message } from 'antd';
import { HistoryOutlined, SaveOutlined } from '@ant-design/icons';
import './PolicyEditor.css';

const { Text } = Typography;

const formatDate = (value) => value ? new Date(value).toLocaleString() : '--';

/**
 * 策略编辑 + 版本历史（备份策略 / 产物生命周期策略共用）。
 *
 * <p>版本历史是追加式的：保存会新增一版，「以此版本新建一版」也是新增一版而不是回退指针，
 * 所以历史里能看出谁在什么时候退回到了哪一版。这里不做任何乐观更新——保存成功后重新拉取，
 * 避免界面上的值和库里真正生效的值不一致。</p>
 *
 * @param fields  字段描述：{name, label, suffix, help, required, type, max}
 * @param load    拉取 {current, history}
 * @param save    提交新值，返回新版本
 * @param applyVersion 以历史版本新建一版
 * @param onSaved 保存成功后的回调，供页面刷新依赖这份策略的其它区块
 */
export default function PolicyEditor({ title, hint, fields, load, save, applyVersion, canManage, onSaved }) {
  const [form] = Form.useForm();
  const [state, setState] = useState({ loading: true, snapshot: null, error: null });
  const [saving, setSaving] = useState(false);
  const [applying, setApplying] = useState(null);

  const reload = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      setState({ loading: false, snapshot: await load(), error: null });
    } catch (error) {
      setState({ loading: false, snapshot: null, error });
    }
  }, [load]);

  useEffect(() => { reload(); }, [reload]);

  const history = state.snapshot?.history || [];
  const current = state.snapshot?.current || {};
  // 用最新版本 ID 当 Form 的 key：保存/回滚后表单会带着新值重挂载，
  // 既不用在 Form 还没挂载时调 setFieldsValue，也不会把用户改了一半的输入留着。
  const formKey = history[0]?.id || 'initial';

  /** 只列出真正改动过的字段，用于保存前的复核。 */
  const pendingChanges = (values) => fields.filter(field => {
    const before = current[field.name];
    const after = values[field.name];
    if (after === undefined || after === null) return false;
    return String(before ?? '') !== String(after);
  });

  const confirmSave = async () => {
    let values;
    try {
      values = await form.validateFields();
    } catch {
      return;
    }
    const changed = pendingChanges(values);
    if (changed.length === 0) {
      message.info('没有改动，无需保存');
      return;
    }
    // Modal.confirm 的内容渲染在 React 树之外，用闭包变量接住原因输入即可，无需受控 state。
    let reason = '';
    Modal.confirm({
      title: '确认保存并立即生效',
      width: 520,
      okText: '确认保存',
      cancelText: '取消',
      content: (
        <Space direction="vertical" size="small" style={{ width: '100%' }}>
          <Text type="secondary">以下值会立刻对系统生效，并记为一个新版本：</Text>
          <Descriptions column={1} size="small" bordered>
            {changed.map(field => (
              <Descriptions.Item key={field.name} label={field.label}>
                <Text delete type="secondary">{current[field.name] ?? '--'}</Text>
                {' → '}
                <Text strong>{values[field.name]}{field.suffix || ''}</Text>
              </Descriptions.Item>
            ))}
          </Descriptions>
          <Input.TextArea rows={2} placeholder="修改原因（可选，会记入版本历史）"
            onChange={event => { reason = event.target.value; }} />
        </Space>
      ),
      onOk: async () => {
        setSaving(true);
        try {
          await save({ ...values, reason: reason.trim() || undefined });
          message.success('策略已保存并生效');
          await reload();
          onSaved?.();
        } finally {
          setSaving(false);
        }
      }
    });
  };

  const confirmApply = (version) => {
    let reason = '';
    Modal.confirm({
      title: `以 v${version.versionNo} 新建一版`,
      width: 520,
      okText: '确认应用',
      cancelText: '取消',
      content: (
        <Space direction="vertical" size="small" style={{ width: '100%' }}>
          <Text type="secondary">
            会把 v{version.versionNo} 的值重新应用一遍并记为新版本（历史不会丢）。
          </Text>
          <Descriptions column={1} size="small" bordered>
            {fields.map(field => (
              <Descriptions.Item key={field.name} label={field.label}>
                {version.payload?.[field.name] ?? '--'}{field.suffix || ''}
              </Descriptions.Item>
            ))}
          </Descriptions>
          <Input.TextArea rows={2} placeholder="回滚原因（可选）"
            onChange={event => { reason = event.target.value; }} />
        </Space>
      ),
      onOk: async () => {
        setApplying(version.id);
        try {
          await applyVersion(version.id, reason.trim() || undefined);
          message.success(`已按 v${version.versionNo} 新建一版`);
          await reload();
          onSaved?.();
        } finally {
          setApplying(null);
        }
      }
    });
  };

  const columns = [
    { title: '版本', dataIndex: 'versionNo', key: 'versionNo', width: 80, render: value => <Tag>v{value}</Tag> },
    { title: '生效时间', dataIndex: 'createdAt', key: 'createdAt', render: formatDate },
    { title: '操作人', dataIndex: 'createdBy', key: 'createdBy', render: value => value || <Text type="secondary">迁移播种</Text> },
    { title: '原因', dataIndex: 'reason', key: 'reason', render: value => value || '--' },
    {
      title: '操作', key: 'actions', width: 150,
      render: (_, item) => canManage
        ? <Button size="small" loading={applying === item.id} onClick={() => confirmApply(item)}>以此版本新建一版</Button>
        : <Text type="secondary">--</Text>
    }
  ];

  if (state.loading && !state.snapshot) return <Card title={title}><Text type="secondary">正在加载策略</Text></Card>;
  if (state.error && !state.snapshot) {
    return (
      <Card title={title}>
        <Alert type="error" showIcon message="策略加载失败" description={state.error.message || '请稍后重试'}
          action={<Button onClick={reload}>重试</Button>} />
      </Card>
    );
  }

  return (
    <Card
      title={title}
      extra={canManage
        ? <Button type="primary" icon={<SaveOutlined />} loading={saving} onClick={confirmSave}>保存并生效</Button>
        : <Text type="secondary">只读（缺少编辑权限）</Text>}
      className="policy-editor"
    >
      <Space direction="vertical" size="middle" style={{ width: '100%' }}>
        {hint && <Text type="secondary">{hint}</Text>}
        <Form key={formKey} form={form} layout="vertical" disabled={!canManage} initialValues={current}>
          <div className="policy-editor-fields">
            {fields.map(field => (
              <Form.Item
                key={field.name}
                name={field.name}
                label={field.label}
                extra={field.help}
                rules={field.required ? [{ required: true, message: `请填写${field.label}` }] : undefined}
              >
                {field.type === 'text'
                  ? <Input maxLength={field.max} placeholder={field.placeholder} />
                  : <InputNumber min={1} max={field.max || 100000} style={{ width: '100%' }} addonAfter={field.suffix} />}
              </Form.Item>
            ))}
          </div>
        </Form>

        <div>
          <Text strong><HistoryOutlined /> 版本历史</Text>
          <Table
            rowKey="id" size="small" style={{ marginTop: 8 }}
            columns={columns} dataSource={history} pagination={{ pageSize: 5 }}
            locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无版本记录" /> }}
          />
        </div>
      </Space>
    </Card>
  );
}
