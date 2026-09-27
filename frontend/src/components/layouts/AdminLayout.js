import React, { useState } from 'react';
import { Layout, Menu, Button, Avatar, Dropdown, ConfigProvider, theme as antdTheme } from 'antd';
import { useNavigate } from 'react-router-dom';
import { DashboardOutlined, UserOutlined, CodeOutlined, LogoutOutlined, MenuFoldOutlined, MenuUnfoldOutlined, SettingOutlined, BarChartOutlined, TagOutlined, FileTextOutlined, DatabaseOutlined, AlertOutlined, SafetyCertificateOutlined, AuditOutlined, DollarOutlined, FileSearchOutlined } from '@ant-design/icons';
import useThemePreference from '../../theme/useThemePreference';
import './adminLayout.css';

const { Header, Sider, Content } = Layout;

const POINT_MANAGEMENT_PERMISSIONS = [
  'ADMIN_POINTS_ADJUST',
  'ADMIN_POINTS_PRICING_MANAGE',
  'ADMIN_TEMPLATE_POLICY_MANAGE'
];

function readCurrentUser() {
  try {
    return JSON.parse(localStorage.getItem('user') || '{}');
  } catch (error) {
    return {};
  }
}

const AdminLayout = ({ children }) => {
  const [collapsed, setCollapsed] = useState(false);
  const navigate = useNavigate();
  const { theme: themePreference } = useThemePreference();
  const dark = themePreference === 'dark';

  const user = readCurrentUser();
  const permissions = new Set(Array.isArray(user.permissions) ? user.permissions : []);

  const handleLogout = () => {
    localStorage.removeItem('token');
    localStorage.removeItem('user');
    navigate('/login');
  };

  const userMenu = [
    {
      key: 'profile',
      label: '个人资料',
      icon: <UserOutlined />,
      onClick: () => navigate('/profile')
    },
    {
      key: 'logout',
      label: '退出登录',
      icon: <LogoutOutlined />,
      onClick: handleLogout
    }
  ];

  const menuItems = [
    { key: 'overview', requiredPermission: 'ADMIN_OVERVIEW_READ', icon: <DashboardOutlined />, label: '运营总览', onClick: () => navigate('/admin/overview') },
    { key: 'alerts', requiredPermission: 'ADMIN_ALERTS_READ', icon: <AlertOutlined />, label: '运营告警', onClick: () => navigate('/admin/alerts') },
    { key: 'entitlement-quality', requiredPermission: 'ADMIN_ENTITLEMENT_QUALITY_READ', icon: <SafetyCertificateOutlined />, label: '授权质量', onClick: () => navigate('/admin/entitlement-quality') },
    { key: 'datasets', requiredPermission: 'ADMIN_DATA_READ', icon: <DatabaseOutlined />, label: '数据集管理', onClick: () => navigate('/admin/datasets') },
    { key: 'audit-logs', requiredPermission: 'ADMIN_AUDIT_READ', icon: <AuditOutlined />, label: '审计日志', onClick: () => navigate('/admin/audit-logs') },
    { key: 'points', requiredPermissions: POINT_MANAGEMENT_PERMISSIONS, icon: <DollarOutlined />, label: '积分管理', onClick: () => navigate('/admin/points') },
    { key: 'dashboard', requiredPermission: 'ADMIN_OVERVIEW_READ', icon: <DashboardOutlined />, label: '管理仪表盘', onClick: () => navigate('/admin') },
    { key: 'analytics', icon: <BarChartOutlined />, label: '数据分析', onClick: () => navigate('/admin/analytics') },
    { key: 'system', icon: <BarChartOutlined />, label: '系统监控', onClick: () => navigate('/admin/system') },
    { key: 'users', requiredPermission: 'ADMIN_USER_READ', icon: <UserOutlined />, label: '用户管理', onClick: () => navigate('/admin/users') },
    { key: 'strategies', icon: <CodeOutlined />, label: '策略管理', onClick: () => navigate('/admin/strategies') },
    { key: 'categories', requiredPermission: 'ADMIN_CATEGORY_POLICY_PUBLISH', icon: <TagOutlined />, label: '策略类型管理', onClick: () => navigate('/admin/categories') },
    { key: 'templates', icon: <FileTextOutlined />, label: '模板管理', onClick: () => navigate('/admin/templates') },
    { key: 'template-reviews', requiredPermission: 'ADMIN_TEMPLATE_REVIEW', icon: <FileSearchOutlined />, label: '模板审核', onClick: () => navigate('/admin/templates/reviews') },
    { key: 'template-types', requiredPermission: 'ADMIN_TEMPLATE_TYPE_MANAGE', icon: <TagOutlined />, label: '模板类型', onClick: () => navigate('/admin/template-types') },
    { key: 'config', icon: <SettingOutlined />, label: '参数配置', onClick: () => navigate('/admin/config') },
    { key: 'backup', requiredPermission: 'ADMIN_BACKUP_READ', icon: <DatabaseOutlined />, label: '备份恢复', onClick: () => navigate('/admin/backup') },
    { key: 'lifecycle', requiredPermission: 'ADMIN_LIFECYCLE_READ', icon: <FileSearchOutlined />, label: '产物生命周期', onClick: () => navigate('/admin/lifecycle') }
  ].filter((item) => (!item.requiredPermission || permissions.has(item.requiredPermission))
    && (!item.requiredPermissions || item.requiredPermissions.some(permission => permissions.has(permission))))
    .map(({ requiredPermission, requiredPermissions, ...item }) => item);

  return (
    <ConfigProvider theme={{ algorithm: dark ? antdTheme.darkAlgorithm : antdTheme.defaultAlgorithm }}>
      <Layout className={`admin-layout ${dark ? 'admin-theme-dark' : 'admin-theme-light'}`}>
      <Sider trigger={null} collapsible collapsed={collapsed}>
        <div className="admin-sider-logo">
          {!collapsed ? '管理后台' : 'Admin'}
        </div>
        <Menu theme={dark ? 'dark' : 'light'} mode="inline" items={menuItems} />
      </Sider>
      <Layout>
        <Header className="admin-header" style={{ padding: 0 }}>
          <Button
            type="text"
            icon={collapsed ? <MenuUnfoldOutlined /> : <MenuFoldOutlined />}
            onClick={() => setCollapsed(!collapsed)}
            style={{ fontSize: '16px', width: 64, height: 64 }}
          />
          <div style={{ float: 'right', marginRight: 20 }}>
            <Dropdown menu={{ items: userMenu }} placement="bottomRight">
              <Button type="text" style={{ height: 64 }}>
                <Avatar icon={<SettingOutlined />} />
                {!collapsed && <span className="admin-identity" style={{ marginLeft: 8 }}>{user.username || '管理员'}</span>}
              </Button>
            </Dropdown>
          </div>
        </Header>
        <Content className="admin-content">
          {children}
        </Content>
      </Layout>
    </Layout>
    </ConfigProvider>
  );
};

export default AdminLayout;
