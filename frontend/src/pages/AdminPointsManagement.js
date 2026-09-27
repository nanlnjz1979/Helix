import React, { useEffect, useMemo } from 'react';
import { Alert, Space, Tabs, Typography } from 'antd';
import { useLocation, useNavigate } from 'react-router-dom';
import AdminPointsAdjustments from './AdminPointsAdjustments';
import AdminPointsPricing from './AdminPointsPricing';
import AdminTemplatePolicy from './AdminTemplatePolicy';

const { Title, Text } = Typography;

const POINT_TABS = [
  {
    key: 'adjustments',
    path: '/admin/points/adjustments',
    permission: 'ADMIN_POINTS_ADJUST',
    label: '积分调整',
    Component: AdminPointsAdjustments
  },
  {
    key: 'pricing',
    path: '/admin/points/pricing',
    permission: 'ADMIN_POINTS_PRICING_MANAGE',
    label: '积分计费规则',
    Component: AdminPointsPricing
  },
  {
    key: 'template-policy',
    path: '/admin/points/template-policy',
    permission: 'ADMIN_TEMPLATE_POLICY_MANAGE',
    label: '模板积分政策',
    Component: AdminTemplatePolicy
  }
];

function readPermissions() {
  try {
    const user = JSON.parse(localStorage.getItem('user') || '{}');
    return new Set(Array.isArray(user.permissions) ? user.permissions : []);
  } catch (error) {
    return new Set();
  }
}

export default function AdminPointsManagement() {
  const location = useLocation();
  const navigate = useNavigate();
  const permissions = useMemo(readPermissions, []);
  const allowedTabs = useMemo(
    () => POINT_TABS.filter(tab => permissions.has(tab.permission)),
    [permissions]
  );
  const activeTab = allowedTabs.find(tab => tab.path === location.pathname);

  useEffect(() => {
    if (allowedTabs.length > 0 && !activeTab) {
      navigate(allowedTabs[0].path, { replace: true });
    }
  }, [activeTab, allowedTabs, navigate]);

  if (allowedTabs.length === 0) {
    return <Alert type="error" showIcon message="没有积分管理权限" />;
  }

  const items = allowedTabs.map(tab => {
    const Component = tab.Component;
    return {
      key: tab.key,
      label: tab.label,
      children: activeTab?.key === tab.key ? <Component /> : null
    };
  });

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div>
        <Title level={3} style={{ margin: 0 }}>积分管理</Title>
        <Text type="secondary">统一管理账户积分调整、回测计费规则和模板积分政策。</Text>
      </div>
      <Tabs
        activeKey={activeTab?.key || allowedTabs[0].key}
        items={items}
        onChange={key => {
          const nextTab = allowedTabs.find(tab => tab.key === key);
          if (nextTab) navigate(nextTab.path);
        }}
      />
    </Space>
  );
}
