import React, { useState } from 'react';
import { Alert, Button, Card, Form, Input, message } from 'antd';
import { LockOutlined, EyeOutlined, EyeInvisibleOutlined, SaveOutlined } from '@ant-design/icons';
import { typedAuthClient } from '../services/typedHelixApi';

/** 取出服务端业务消息（如「当前密码不正确」）；TypedApiError 自带的 HTTP 描述不适合直接给用户看。 */
function serverMessage(error, fallback) {
  return error?.response?.data?.message || error?.message || fallback;
}

/**
 * 自助修改登录密码。
 *
 * <p>走 {@code POST /api/v1/me/password}：需要当前密码确认身份，强度要求与注册一致。
 * 提交后的失败原因（当前密码不对、新密码太短）由服务端给出并直接展示在表单上方。</p>
 */
const PasswordChange = () => {
  const [form] = Form.useForm();
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const handleSubmit = async (values) => {
    setLoading(true);
    setError('');
    try {
      await typedAuthClient.changeOwnPassword({
        currentPassword: values.currentPassword,
        newPassword: values.newPassword
      });
      message.success('密码修改成功');
      form.resetFields();
    } catch (err) {
      setError(serverMessage(err, '密码修改失败，请稍后再试'));
    } finally {
      setLoading(false);
    }
  };

  return (
    <Card title="修改密码" extra="修改后其他设备上的登录状态不会自动失效">
      <p style={{ marginTop: 0, marginBottom: 16 }}>
        请输入当前密码与新密码。新密码长度需为 8–128 位，建议混合大小写字母、数字和符号。
      </p>

      {error ? (
        <Alert type="error" showIcon message={error} style={{ marginBottom: 16 }} />
      ) : null}

      <Form form={form} layout="vertical" onFinish={handleSubmit}>
        {/* 栅格类由 Profile.css 提供：本组件只在个人资料页使用 */}
        <div className="profile-grid">
          <Form.Item
            label="当前密码"
            name="currentPassword"
            rules={[{ required: true, message: '请输入当前密码' }]}
          >
            <Input.Password
              prefix={<LockOutlined />}
              placeholder="请输入当前密码"
              autoComplete="current-password"
              iconRender={(visible) => (visible ? <EyeOutlined /> : <EyeInvisibleOutlined />)}
            />
          </Form.Item>

          <Form.Item
            label="新密码"
            name="newPassword"
            rules={[
              { required: true, message: '请输入新密码' },
              { min: 8, max: 128, message: '新密码长度需为 8–128 位' }
            ]}
          >
            <Input.Password
              prefix={<LockOutlined />}
              placeholder="请输入新密码"
              autoComplete="new-password"
              iconRender={(visible) => (visible ? <EyeOutlined /> : <EyeInvisibleOutlined />)}
            />
          </Form.Item>

          <Form.Item
            label="确认新密码"
            name="confirmPassword"
            dependencies={['newPassword']}
            rules={[
              { required: true, message: '请确认新密码' },
              ({ getFieldValue }) => ({
                validator(_, value) {
                  if (!value || getFieldValue('newPassword') === value) {
                    return Promise.resolve();
                  }
                  return Promise.reject(new Error('两次输入的新密码不一致'));
                }
              })
            ]}
          >
            <Input.Password
              prefix={<LockOutlined />}
              placeholder="请再次输入新密码"
              autoComplete="new-password"
              iconRender={(visible) => (visible ? <EyeOutlined /> : <EyeInvisibleOutlined />)}
            />
          </Form.Item>

        </div>

        <Form.Item style={{ marginBottom: 0 }}>
          <Button type="primary" icon={<SaveOutlined />} htmlType="submit" loading={loading}>
            保存新密码
          </Button>
        </Form.Item>
      </Form>
    </Card>
  );
};

export default PasswordChange;
