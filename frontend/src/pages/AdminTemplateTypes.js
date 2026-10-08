import React, { useEffect, useState } from 'react';
import { Alert, Button, Card, Form, Input, InputNumber, Modal, Space, Tag, Typography, message } from 'antd';
import Table from '../components/SkeletonTable';
import { EditOutlined, PlusOutlined, StopOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const empty = { code: '', name: '', description: '', sortOrder: 0 };

export default function AdminTemplateTypes() {
  const [form] = Form.useForm();
  const [items, setItems] = useState([]);
  const [open, setOpen] = useState(false);
  const [editing, setEditing] = useState(null);
  const [error, setError] = useState(null);

  const load = () => typedAdminClient.listTemplateTypes().then(setItems).catch(setError);
  useEffect(() => { load(); }, []);
  const show = (item = null) => { setEditing(item); form.setFieldsValue(item || empty); setOpen(true); };
  const save = async () => {
    try {
      const values = await form.validateFields();
      if (editing) await typedAdminClient.updateTemplateType(editing.id, values);
      else await typedAdminClient.createTemplateType(values);
      message.success('模板类型已保存'); setOpen(false); load();
    } catch (value) { if (!value?.errorFields) message.error(value?.message || '保存模板类型失败'); }
  };
  const disable = (item) => Modal.confirm({ title: `停用模板类型“${item.name}”？`, okText: '停用', cancelText: '取消', onOk: async () => {
    try { await typedAdminClient.disableTemplateType(item.id); message.success('模板类型已停用'); load(); }
    catch (value) { message.error(value?.message || '停用模板类型失败'); }
  }});
  const columns = [
    { title: '编码', dataIndex: 'code', key: 'code' },
    { title: '名称', dataIndex: 'name', key: 'name' },
    { title: '状态', dataIndex: 'status', key: 'status', render: (value) => <Tag color={value === 'active' ? 'success' : 'default'}>{value}</Tag> },
    { title: '排序', dataIndex: 'sortOrder', key: 'sortOrder' },
    { title: '操作', key: 'actions', render: (_, item) => <Space><Button icon={<EditOutlined />} onClick={() => show(item)}>编辑</Button>{item.status === 'active' && <Button danger icon={<StopOutlined />} onClick={() => disable(item)}>停用</Button>}</Space> }
  ];
  return <div>
    <Space style={{ width: '100%', justifyContent: 'space-between', marginBottom: 16 }}><Typography.Title level={2} style={{ margin: 0 }}>模板类型</Typography.Title><Button type="primary" icon={<PlusOutlined />} onClick={() => show()}>新增模板类型</Button></Space>
    {error && <Alert type="error" showIcon message="模板类型加载失败" description={error.message || '请稍后重试'} action={<Button onClick={load}>重试</Button>} />}
    <Card><Table rowKey="id" dataSource={items} columns={columns} pagination={false} /></Card>
    <Modal open={open} title={editing ? '编辑模板类型' : '新增模板类型'} okText="保存模板类型" cancelText="取消" onOk={save} onCancel={() => setOpen(false)}>
      <Form form={form} layout="vertical"><Form.Item label="编码" name="code" rules={[{ required: true }]}><Input /></Form.Item><Form.Item label="名称" name="name" rules={[{ required: true }]}><Input /></Form.Item><Form.Item label="描述" name="description"><Input.TextArea rows={3} /></Form.Item><Form.Item label="排序" name="sortOrder" rules={[{ required: true }]}><InputNumber min={0} precision={0} /></Form.Item></Form>
    </Modal>
  </div>;
}
