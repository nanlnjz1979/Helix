import React, { useCallback, useState } from 'react';
import { Alert, Button, Card, Form, Input, Space, Typography } from 'antd';
import { ArrowLeftOutlined, CheckCircleOutlined, SendOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

function idempotencyKey(categoryId) {
  return `category-policy-${categoryId}-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

export default function AdminCategoryPolicyPublish() {
  const navigate = useNavigate();
  const { categoryId } = useParams();
  const [form] = Form.useForm();
  const [state, setState] = useState({ loading: false, result: null, error: null });
  const [requestKey, setRequestKey] = useState(null);

  const publish = useCallback(async (values, retryKey = null) => {
    const currentRequestKey = retryKey || idempotencyKey(categoryId);
    setRequestKey(currentRequestKey);
    setState({ loading: true, result: null, error: null });
    try {
      const result = await typedAdminClient.publishCategoryPolicy(
        categoryId,
        { policyVersionId: values.policyVersionId.trim(), reason: values.reason.trim() },
        currentRequestKey
      );
      setState({ loading: false, result, error: null });
    } catch (error) {
      setState({ loading: false, result: null, error });
    }
  }, [categoryId]);

  const errorStatus = state.error?.response?.status;
  const errorMessage = state.error?.response?.data?.message || '策略发布失败，请稍后重试。';

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <Button type="link" icon={<ArrowLeftOutlined />} onClick={() => navigate(`/admin/categories/${categoryId}`)}>
        返回类别详情
      </Button>
      <div>
        <Title level={3} style={{ margin: 0 }}>发布类别策略</Title>
        <Text type="secondary">将已创建的策略版本设为该人员类别的当前有效版本，发布动作可审计且可幂等重放。</Text>
      </div>
      {state.error && (
        <Alert
          type="error"
          showIcon
          message={errorStatus === 403 ? '没有类别策略发布权限' : '类别策略发布失败'}
          description={errorStatus === 403 ? '请联系系统管理员开通 ADMIN_CATEGORY_POLICY_PUBLISH 权限。' : errorMessage}
          action={<Button onClick={() => publish(form.getFieldsValue(), requestKey)}>重新提交</Button>}
        />
      )}
      {state.result && (
        <Alert
          type="success"
          showIcon
          icon={<CheckCircleOutlined />}
          message={state.result.replayed ? '策略发布请求已幂等确认' : '策略发布成功'}
          description={(
            <Space direction="vertical" size={2}>
              <span>类别 {state.result.categoryId} 的策略已切换为有效状态。</span>
              <Text strong>当前策略版本：{state.result.policyVersionId}</Text>
            </Space>
          )}
        />
      )}
      <Card title="发布信息">
        <Form
          form={form}
          layout="vertical"
          onFinish={publish}
          onValuesChange={() => setRequestKey(null)}
          initialValues={{ policyVersionId: '', reason: '' }}
        >
          <Form.Item
            label="策略版本"
            name="policyVersionId"
            rules={[{ required: true, whitespace: true, message: '请输入策略版本 ID' }]}
          >
            <Input placeholder="例如 sv_2026_08_14" disabled={state.loading} />
          </Form.Item>
          <Form.Item
            label="发布理由"
            name="reason"
            rules={[{ required: true, whitespace: true, max: 500, message: '请输入 500 字以内的发布理由' }]}
          >
            <Input.TextArea rows={4} placeholder="说明本次发布的变更和审核依据" disabled={state.loading} />
          </Form.Item>
          <Button type="primary" htmlType="submit" icon={<SendOutlined />} loading={state.loading}>
            发布策略
          </Button>
        </Form>
      </Card>
    </Space>
  );
}
