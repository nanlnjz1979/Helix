import React, { useEffect, useState } from 'react';
import { Alert, Button, Card, Form, InputNumber, Space, Spin, Typography, message } from 'antd';
import { SaveOutlined, UploadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const toFormValues = (policy) => policy && ({
  publishFeePoints: Number(policy.publishFeePoints),
  clonePriceMin: Number(policy.clonePriceMin),
  clonePriceMax: Number(policy.clonePriceMax),
  maxTagCount: policy.maxTagCount,
  maxTagLength: policy.maxTagLength
});

/** 政策状态码到中文；未收录的取值原样显示，避免新增状态被吞掉。 */
const POLICY_STATUS_LABELS = { draft: '草稿', published: '已发布' };

export default function AdminTemplatePolicy() {
  const [form] = Form.useForm();
  const [policy, setPolicy] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  const load = () => {
    setLoading(true); setError(null);
    return typedAdminClient.getTemplatePolicy().then((value) => {
      setPolicy(value); form.setFieldsValue(toFormValues(value));
    }).catch(setError).finally(() => setLoading(false));
  };
  useEffect(() => { load(); }, []);

  const save = async () => {
    try {
      const values = await form.validateFields();
      const saved = await typedAdminClient.createTemplatePolicy(values);
      message.success(`政策草稿 v${saved.versionNo} 已保存`);
      setPolicy(saved);
    } catch (value) {
      if (!value?.errorFields) message.error(value?.message || '保存政策失败');
    }
  };
  const publish = async () => {
    if (!policy?.versionNo) return;
    try {
      const published = await typedAdminClient.publishTemplatePolicy(policy.versionNo);
      setPolicy(published); message.success(`政策 v${published.versionNo} 已发布`);
    } catch (value) { message.error(value?.message || '发布政策失败'); }
  };

  return <div>
    <Typography.Title level={3}>模板积分政策</Typography.Title>
    {error && <Alert type="error" showIcon message="政策加载失败" description={error.message || '请稍后重试'} action={<Button onClick={load}>重试</Button>} />}
    <Card title={policy ? `当前版本 v${policy.versionNo}（${POLICY_STATUS_LABELS[policy.status] || policy.status}）` : '模板政策'}>
      {loading ? <Spin /> : <Form form={form} layout="vertical">
        <Space wrap>
          <Form.Item label="发布费（积分）" name="publishFeePoints" rules={[{ required: true }]}><InputNumber min={0} precision={2} /></Form.Item>
          <Form.Item label="克隆最低价" name="clonePriceMin" rules={[{ required: true }]}><InputNumber min={0} precision={2} /></Form.Item>
          <Form.Item label="克隆最高价" name="clonePriceMax" rules={[{ required: true }]}><InputNumber min={0} precision={2} /></Form.Item>
          <Form.Item label="最多标签数" name="maxTagCount" rules={[{ required: true }]}><InputNumber min={1} precision={0} /></Form.Item>
          <Form.Item label="标签最大长度" name="maxTagLength" rules={[{ required: true }]}><InputNumber min={1} precision={0} /></Form.Item>
        </Space>
        <Space>
          <Button type="primary" icon={<SaveOutlined />} onClick={save}>保存政策草稿</Button>
          {policy?.status === 'draft' && <Button icon={<UploadOutlined />} onClick={publish}>发布当前政策</Button>}
        </Space>
      </Form>}
    </Card>
  </div>;
}
