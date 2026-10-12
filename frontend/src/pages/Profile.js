import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Form, Input, Radio, Space, Tag, Typography, message, theme } from 'antd';
import {
  CreditCardOutlined,
  EditOutlined,
  MailOutlined,
  PhoneOutlined,
  ReloadOutlined,
  SafetyCertificateOutlined,
  SaveOutlined,
  UserOutlined
} from '@ant-design/icons';
import { Link } from 'react-router-dom';
import PasswordChange from '../components/PasswordChange';
import useThemePreference from '../theme/useThemePreference';
import { typedAuthClient, typedEntitlementClient } from '../services/typedHelixApi';
import './Profile.css';

const { Title, Text } = Typography;

/** 角色是固定枚举，可以前端映射；人员类别名称以权益接口为准（服务端可随时改名）。 */
const ROLE_LABEL = { admin: '管理员', user: '普通用户' };

/** 取出服务端业务消息（如「用户名已被占用」）；TypedApiError 自带的 HTTP 描述不适合直接给用户看。 */
function serverMessage(error, fallback) {
  return error?.response?.data?.message || error?.message || fallback;
}

/**
 * 可选字段的空值不应触发格式校验，因此用自定义校验器而不是 pattern。
 * 必须包成 `{ validator }`：antd 把裸函数当作 RuleRender（会拿它去取 RuleObject），
 * 直接返回 Promise 会被误当成规则对象，校验就静默失效了。
 */
const optionalPattern = (pattern, text) => ({
  validator: (_, value) => (
    !value || pattern.test(value) ? Promise.resolve() : Promise.reject(new Error(text))
  )
});


/**
 * 把更新后的身份合并进 localStorage 的 user 缓存。
 *
 * <p>外壳与若干页面（管理后台入口、积分页等）仍以那份缓存为准，不更新的话改了名字
 * 也要等重新登录才生效。合并而非覆盖，避免丢掉缓存里已有的字段。</p>
 */
function syncCachedUser(identity) {
  try {
    const cached = JSON.parse(window.localStorage.getItem('user') || 'null');
    window.localStorage.setItem('user', JSON.stringify({ ...(cached || {}), ...identity }));
  } catch (error) {
    // 缓存损坏时忽略：下次登录 finishSession 会用服务端身份重建
  }
}

const Profile = () => {
  const { token } = theme.useToken();
  const { theme: themePreference, setTheme } = useThemePreference();
  const [profile, setProfile] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [editing, setEditing] = useState(false);
  const [saving, setSaving] = useState(false);
  const [categoryName, setCategoryName] = useState('');
  const [form] = Form.useForm();

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      setProfile(await typedAuthClient.me());
    } catch (err) {
      setError(serverMessage(err, '加载个人资料失败'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  // 人员类别名单独取权益接口；失败就退回显示类别 code，不影响页面其它部分
  useEffect(() => {
    let active = true;
    typedEntitlementClient.getMine()
      .then((entitlement) => { if (active) setCategoryName(entitlement?.category?.name || ''); })
      .catch(() => { if (active) setCategoryName(''); });
    return () => { active = false; };
  }, []);

  // 表单初值跟随已加载的资料；取消编辑时 resetFields 会回到这里
  const formValues = useMemo(() => ({
    username: profile?.username || '',
    fullName: profile?.fullName || '',
    phone: profile?.phone || ''
  }), [profile]);

  // 表单初值跟随已加载的资料；取消编辑时 resetFields 会回到这里。
  // 资料未就绪时表单还没挂载，此时调用会触发 antd「useForm 未连接」告警，所以先判空。
  useEffect(() => {
    if (!profile) return;
    form.setFieldsValue(formValues);
  }, [form, formValues, profile]);

  const handleSave = async () => {
    let values;
    try {
      values = await form.validateFields();
    } catch {
      return; // 字段下方的校验提示已经说明了问题
    }
    setSaving(true);
    try {
      const next = await typedAuthClient.updateProfile({
        username: (values.username || '').trim(),
        fullName: (values.fullName || '').trim(),
        phone: (values.phone || '').trim()
      });
      setProfile(next);
      syncCachedUser(next);
      setEditing(false);
      message.success('个人资料已更新');
    } catch (err) {
      message.error(serverMessage(err, '保存失败，请稍后再试'));
    } finally {
      setSaving(false);
    }
  };

  const cancelEditing = () => {
    form.resetFields();
    setEditing(false);
  };

  if (loading && !profile) {
    return <Card loading />;
  }

  if (error && !profile) {
    return (
      <div>
        <Alert
          type="error"
          showIcon
          message={error}
          action={<Button onClick={load}>重试</Button>}
        />
      </div>
    );
  }

  const displayName = profile.fullName || profile.username || profile.email;
  const avatarChar = String(displayName).trim().charAt(0) || '?';

  return (
    <div>
      <div className="profile-page-header">
        <div>
          <Title level={3} style={{ margin: 0 }}>个人资料</Title>
          <Text type="secondary">账号身份、展示资料与登录偏好</Text>
        </div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={loading}>刷新</Button>
      </div>

      <Card style={{ marginBottom: 16 }}>
        <div className="profile-identity">
          <span
            className="profile-avatar"
            aria-hidden="true"
            style={{ background: token.colorFillSecondary, color: token.colorTextSecondary }}
          >
            {avatarChar}
          </span>
          <div className="profile-identity-main">
            <span className="profile-identity-name">{displayName}</span>
            <Text type="secondary">{profile.email}</Text>
            <div className="profile-tag-row">
              <Tag color="blue">{ROLE_LABEL[profile.role] || profile.role}</Tag>
              {profile.memberCategory ? (
                <Tag>{categoryName || profile.memberCategory}</Tag>
              ) : null}
              <Tag color={profile.status === 'active' ? 'success' : 'default'}>
                {profile.status === 'active' ? '账号正常' : '账号已停用'}
              </Tag>
            </div>
            <div className="profile-links">
              <Link to="/security"><SafetyCertificateOutlined /> 安全与设备</Link>
              <Link to="/credits"><CreditCardOutlined /> 积分与权益</Link>
            </div>
          </div>
        </div>
      </Card>

      <Card
        title="基本信息"
        style={{ marginBottom: 16 }}
        extra={!editing ? (
          <Button icon={<EditOutlined />} onClick={() => setEditing(true)}>编辑资料</Button>
        ) : (
          <Space>
            <Button type="primary" icon={<SaveOutlined />} loading={saving} onClick={handleSave}>保存</Button>
            <Button onClick={cancelEditing} disabled={saving}>取消</Button>
          </Space>
        )}
      >
        <Form form={form} layout="vertical" initialValues={formValues}>
          <div className="profile-grid">
            <Form.Item
              label="用户名"
              name="username"
              rules={[
                { required: true, message: '请输入用户名' },
                { min: 3, max: 60, message: '用户名长度需为 3–60 个字符' },
                optionalPattern(/^[\p{L}\p{N}_-]+$/u, '只能包含中英文、数字、下划线和连字符')
              ]}
            >
              <Input disabled={!editing} prefix={<UserOutlined />} placeholder="用于在平台内展示" />
            </Form.Item>
            <Form.Item
              label="姓名"
              name="fullName"
              rules={[{ max: 60, message: '姓名不能超过 60 个字符' }]}
            >
              <Input disabled={!editing} placeholder="选填，如：张三" />
            </Form.Item>
            <Form.Item
              label="手机号"
              name="phone"
              rules={[optionalPattern(/^1[3-9]\d{9}$/, '请输入有效的手机号码')]}
            >
              <Input disabled={!editing} prefix={<PhoneOutlined />} placeholder="选填，11 位手机号" />
            </Form.Item>
            <Form.Item label="邮箱" extra="邮箱是登录账号，修改需要走邮箱验证流程">
              <Input value={profile.email} prefix={<MailOutlined />} disabled />
            </Form.Item>
          </div>
        </Form>
      </Card>

      <Card title="界面偏好" style={{ marginBottom: 16 }}>
        <Form layout="vertical">
          <Form.Item
            label="主题"
            extra="公开首页固定使用 Evidence First 深色风格；此设置控制登录后的工作台和管理后台。"
          >
            <Radio.Group
              aria-label="界面主题"
              value={themePreference}
              onChange={(event) => setTheme(event.target.value)}
              optionType="button"
              options={[
                { value: 'light', label: '浅色（管理后台）' },
                { value: 'dark', label: '深色（研究终端）' }
              ]}
            />
          </Form.Item>
        </Form>
      </Card>

      <PasswordChange />
    </div>
  );
};

export default Profile;
