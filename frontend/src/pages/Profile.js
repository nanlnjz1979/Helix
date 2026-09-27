import React, { useState } from 'react';
import { Card, Form, Input, Button, Divider, Select, message } from 'antd';
import { UserOutlined, MailOutlined, PhoneOutlined, EditOutlined, SaveOutlined } from '@ant-design/icons';
import { useSelector, useDispatch } from 'react-redux';
import PasswordChange from '../components/PasswordChange';
import useThemePreference from '../theme/useThemePreference';
import { readThemePreference } from '../theme/theme';

const Profile = () => {
  const { user } = useSelector(state => state.auth);
  const dispatch = useDispatch();
  const [editing, setEditing] = useState(false);
  const [profileForm] = Form.useForm();
  const { theme, setTheme } = useThemePreference();

  // 初始化表单数据
  React.useEffect(() => {
    if (user) {
      profileForm.setFieldsValue({
        username: user.username || '',
        email: user.email || '',
        phone: user.phone || '',
        fullName: user.fullName || ''
      });
    }
  }, [user, profileForm]);

  // 保存用户资料
  const handleSaveProfile = () => {
    profileForm.validateFields().then(values => {
      // 在实际应用中，这里应该调用API更新用户资料
      dispatch({ 
        type: 'UPDATE_USER_PROFILE', 
        payload: { ...user, ...values, theme: user?.theme || readThemePreference() }
      });
      setEditing(false);
      message.success('个人资料已更新');
    });
  };



  return (
    <div>
      <h2>个人资料</h2>
      
      <Card title="基本信息" style={{ marginBottom: 16 }}>
        <Form form={profileForm} layout="vertical">
          <Form.Item
            label="用户名"
            name="username"
            rules={[{ required: true, message: '请输入用户名' }]}
          >
            <Input disabled={!editing} prefix={<UserOutlined />} />
          </Form.Item>
          
          <Form.Item
            label="邮箱"
            name="email"
            rules={[
              { required: true, message: '请输入邮箱' },
              { type: 'email', message: '请输入有效的邮箱地址' }
            ]}
          >
            <Input disabled={!editing} prefix={<MailOutlined />} />
          </Form.Item>
          
          <Form.Item
            label="手机号"
            name="phone"
            rules={[
              { required: true, message: '请输入手机号' },
              { pattern: /^1[3-9]\d{9}$/, message: '请输入有效的手机号码' }
            ]}
          >
            <Input disabled={!editing} prefix={<PhoneOutlined />} />
          </Form.Item>
          
          <Form.Item
            label="姓名"
            name="fullName"
            rules={[{ required: true, message: '请输入姓名' }]}
          >
            <Input disabled={!editing} />
          </Form.Item>
          
          {!editing ? (
            <Button 
              type="primary" 
              icon={<EditOutlined />} 
              onClick={() => setEditing(true)}
            >
              编辑资料
            </Button>
          ) : (
            <div>
              <Button 
                type="primary" 
                icon={<SaveOutlined />} 
                onClick={handleSaveProfile}
                style={{ marginRight: 8 }}
              >
                保存
              </Button>
              <Button onClick={() => {
                setEditing(false);
                profileForm.resetFields();
              }}>
                取消
              </Button>
            </div>
          )}
        </Form>
      </Card>
      
      <Divider />

      <Card title="界面偏好" style={{ marginBottom: 16 }}>
        <Form layout="vertical">
          <Form.Item label="主题" extra="公开首页固定使用 Evidence First 深色风格；此设置控制登录后的工作台和管理后台。">
            <Select
              aria-label="界面主题"
              value={theme}
              onChange={setTheme}
              options={[
                { value: 'light', label: '浅色（管理后台默认）' },
                { value: 'dark', label: '深色（研究终端）' }
              ]}
            />
          </Form.Item>
        </Form>
      </Card>

      <Divider />
      
      <PasswordChange />
    </div>
  );
};

export default Profile;
