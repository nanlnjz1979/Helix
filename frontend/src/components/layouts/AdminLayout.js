import React, { useEffect, useState } from 'react';
import { Layout, Menu, Button, Avatar, Dropdown, ConfigProvider, theme as antdTheme } from 'antd';
import { useLocation, useNavigate } from 'react-router-dom';
import { DashboardOutlined, UserOutlined, CodeOutlined, LogoutOutlined, MenuFoldOutlined, MenuUnfoldOutlined, SettingOutlined, BarChartOutlined, MonitorOutlined, TagOutlined, FileTextOutlined, DatabaseOutlined, CloudServerOutlined, AlertOutlined, SafetyCertificateOutlined, AuditOutlined, DollarOutlined, FileSearchOutlined, HistoryOutlined, ArrowLeftOutlined } from '@ant-design/icons';
import useThemePreference from '../../theme/useThemePreference';
import './adminLayout.css';

const { Header, Sider, Content } = Layout;

const POINT_MANAGEMENT_PERMISSIONS = [
  'ADMIN_POINTS_ADJUST',
  'ADMIN_POINTS_PRICING_MANAGE',
  'ADMIN_TEMPLATE_POLICY_MANAGE'
];

// 侧栏按职能域分五个二级分类，替代原先 17 项平铺。
// 每项仍保留原有的 requiredPermission(s) 语义：权限不满足的项被过滤，
// 某项被过滤后若整个分组为空，则该分组标题一并隐藏（见下方 menuItems 组装）。
// route 单独列出，既用于点击跳转，也用于按当前地址反查选中项与默认展开的分组。
const ADMIN_NAV_GROUPS = [
  {
    key: 'monitoring',
    label: '运营监控',
    items: [
      { key: 'overview', route: '/admin/overview', requiredPermission: 'ADMIN_OVERVIEW_READ', icon: <DashboardOutlined />, label: '运营总览' },
      { key: 'alerts', route: '/admin/alerts', requiredPermission: 'ADMIN_ALERTS_READ', icon: <AlertOutlined />, label: '运营告警' },
      { key: 'analytics', route: '/admin/analytics', requiredPermission: 'ADMIN_OVERVIEW_READ', icon: <BarChartOutlined />, label: '数据分析' },
      { key: 'system', route: '/admin/system', requiredPermission: 'ADMIN_OVERVIEW_READ', icon: <MonitorOutlined />, label: '系统监控' }
    ]
  },
  {
    key: 'user-entitlements',
    label: '用户与权益',
    items: [
      { key: 'users', route: '/admin/users', requiredPermission: 'ADMIN_USER_READ', icon: <UserOutlined />, label: '用户管理' },
      { key: 'entitlement-quality', route: '/admin/entitlement-quality', requiredPermission: 'ADMIN_ENTITLEMENT_QUALITY_READ', icon: <SafetyCertificateOutlined />, label: '授权质量' },
      { key: 'points', route: '/admin/points', requiredPermissions: POINT_MANAGEMENT_PERMISSIONS, icon: <DollarOutlined />, label: '积分管理' }
    ]
  },
  {
    key: 'content',
    label: '策略与模板',
    items: [
      { key: 'strategies', route: '/admin/strategies', requiredPermission: 'ADMIN_STRATEGY_READ', icon: <CodeOutlined />, label: '策略管理' },
      { key: 'categories', route: '/admin/categories', requiredPermission: 'ADMIN_STRATEGY_CATEGORY_MANAGE', icon: <TagOutlined />, label: '策略分类' },
      { key: 'templates', route: '/admin/templates', icon: <FileTextOutlined />, label: '模板管理' },
      { key: 'template-reviews', route: '/admin/templates/reviews', requiredPermission: 'ADMIN_TEMPLATE_REVIEW', icon: <FileSearchOutlined />, label: '模板审核' }
    ]
  },
  {
    key: 'data',
    label: '数据管理',
    items: [
      { key: 'datasets', route: '/admin/datasets', requiredPermission: 'ADMIN_DATA_READ', icon: <DatabaseOutlined />, label: '数据集管理' }
    ]
  },
  {
    key: 'system-ops',
    label: '系统运维',
    items: [
      { key: 'config', route: '/admin/config', icon: <SettingOutlined />, label: '参数配置' },
      { key: 'backup', route: '/admin/backup', requiredPermission: 'ADMIN_BACKUP_READ', icon: <CloudServerOutlined />, label: '备份恢复' },
      { key: 'lifecycle', route: '/admin/lifecycle', requiredPermission: 'ADMIN_LIFECYCLE_READ', icon: <HistoryOutlined />, label: '产物生命周期' },
      { key: 'audit-logs', route: '/admin/audit-logs', requiredPermission: 'ADMIN_AUDIT_READ', icon: <AuditOutlined />, label: '审计日志' }
    ]
  }
];

function readCurrentUser() {
  try {
    return JSON.parse(localStorage.getItem('user') || '{}');
  } catch (error) {
    return {};
  }
}

// 用最长前缀匹配当前地址，避免 /admin/templates/reviews 被 /admin/templates 抢走选中态
function matchActiveItem(pathname) {
  return ADMIN_NAV_GROUPS
    .flatMap((group) => group.items.map((item) => ({ ...item, groupKey: group.key })))
    .filter((item) => pathname === item.route || pathname.startsWith(`${item.route}/`))
    .sort((a, b) => b.route.length - a.route.length)[0] || null;
}

const AdminLayout = ({ children }) => {
  const [collapsed, setCollapsed] = useState(false);
  const navigate = useNavigate();
  const location = useLocation();
  const { theme: themePreference } = useThemePreference();
  const dark = themePreference === 'dark';

  const user = readCurrentUser();
  const permissions = new Set(Array.isArray(user.permissions) ? user.permissions : []);

  // 当前页命中的菜单项与所属分组：决定高亮项，并让所在分组默认展开
  const activeItem = matchActiveItem(location.pathname);
  const selectedKeys = activeItem ? [activeItem.key] : [];
  const activeGroupKey = activeItem ? activeItem.groupKey : null;
  const [openKeys, setOpenKeys] = useState(() => (activeGroupKey ? [activeGroupKey] : []));
  // 通过页面内链接跨分组跳转时，把目标分组也展开（只增不减，不覆盖用户手动收起的其它分组）
  useEffect(() => {
    if (!activeGroupKey) return;
    setOpenKeys((keys) => (keys.includes(activeGroupKey) ? keys : [...keys, activeGroupKey]));
  }, [activeGroupKey]);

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

  // 组装菜单：先按权限过滤各项，再丢掉过滤后为空的分组
  const menuItems = ADMIN_NAV_GROUPS
    .map((group) => ({
      key: group.key,
      label: group.label,
      children: group.items
        .filter((item) => (!item.requiredPermission || permissions.has(item.requiredPermission))
          && (!item.requiredPermissions || item.requiredPermissions.some((permission) => permissions.has(permission))))
        .map(({ requiredPermission, requiredPermissions, route, ...item }) => ({
          ...item,
          onClick: () => navigate(route)
        }))
    }))
    .filter((group) => group.children.length > 0);

  return (
    <ConfigProvider theme={{
      algorithm: dark ? antdTheme.darkAlgorithm : antdTheme.defaultAlgorithm,
      // 与工作台共用同一套品牌色与状态色，避免后台和工作台是两套主色。
      token: dark
        ? { colorPrimary: '#32F08C', colorSuccess: '#73d13d', colorError: '#ff7875', colorWarning: '#ffc53d', colorInfo: '#69b1ff' }
        : { colorPrimary: '#0A804F', colorSuccess: '#237804', colorError: '#cf1322', colorWarning: '#d48806', colorInfo: '#1677ff' },
      // 夜间品牌绿是荧光绿，主按钮文字要转深色。用 Button 的组件级令牌，
      // 不用全局 colorTextLightSolid —— 后者是暗色 Menu 文字色的来源，
      // 改成深色会让侧栏菜单项在深色侧栏上几乎看不见。
      components: {
        Button: { primaryColor: dark ? '#0B1114' : '#FFFFFF', dangerColor: dark ? '#0B1114' : '#FFFFFF' },
        // antd 暗色菜单默认给子菜单一层 #000c17 的深色带，在深色侧栏上会显出一条
        // 更黑的横带。改成透明，让侧栏底色统一。groupTitleColor 用次要文字色。
        Menu: {
          itemBg: 'transparent',
          subMenuItemBg: 'transparent',
          popupBg: dark ? '#111A1E' : '#FFFFFF',
          groupTitleColor: dark ? '#9AACAE' : '#5C6B7A'
        }
      }
    }}>
      <Layout className={`admin-layout ${dark ? 'admin-theme-dark' : 'admin-theme-light'}`}>
      <Sider trigger={null} collapsible collapsed={collapsed}>
        <div className="admin-sider-logo">
          {!collapsed ? '管理后台' : 'Admin'}
        </div>
        <Menu
          theme={dark ? 'dark' : 'light'}
          mode="inline"
          items={menuItems}
          selectedKeys={selectedKeys}
          openKeys={openKeys}
          onOpenChange={setOpenKeys}
        />
        {/* 与管理后台入口对称的反向入口：管理员从工作台进来后，从这里退回工作台 */}
        <button
          type="button"
          className="admin-workspace-return"
          onClick={() => navigate('/dashboard')}
          title="返回工作台"
        >
          <ArrowLeftOutlined />
          {!collapsed && <span>返回工作台</span>}
        </button>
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
