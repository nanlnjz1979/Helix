import React, { useEffect } from 'react';
import { Routes, Route, Navigate } from 'react-router-dom';

import { useSelector } from 'react-redux';
import './App.css';

// 导入页面组件
import Register from './pages/Register';
import Dashboard from './pages/Dashboard';
import Market from './pages/Market';
import Strategy from './pages/Strategy';
import MyStrategies from './pages/MyStrategies';
import BacktestCreate from './pages/BacktestCreate';
import BacktestResultSummary from './pages/BacktestResultSummary.tsx';
import BacktestRunDetail from './pages/BacktestRunDetail';
import BacktestRunList from './pages/BacktestRunList';
import BacktestComparison from './pages/BacktestComparison';
import FactorResearch from './pages/FactorResearch';
import Trading from './pages/Trading';
import Profile from './pages/Profile';
import SecurityCenter from './pages/SecurityCenter';
import Entitlements from './pages/Entitlements';
import FAQ from './pages/FAQ';
import IndicatorGuide from './pages/help/IndicatorGuide';
import HelpCenterLayout from './pages/help/HelpCenterLayout';
import GettingStarted from './pages/help/GettingStarted';
import Glossary from './pages/help/Glossary';
import ErrorCodes from './pages/help/ErrorCodes';
import PointsGuide from './pages/help/PointsGuide';
import CostsGuide from './pages/help/CostsGuide';
import ExpressionBuilder from './pages/help/ExpressionBuilder';
// 导入管理员页面组件
import AdminUsers from './pages/AdminUsers';
import AdminStrategies from './pages/AdminStrategies';
import AdminAnalytics from './pages/AdminAnalytics';
import AdminSystemMonitor from './pages/AdminSystemMonitor';
import AdminCategories from './pages/AdminCategories';
import AdminCategoryDetails from './pages/AdminCategoryDetails';
import AdminTemplates from './pages/AdminTemplates';
import AdminTemplateEdit from './pages/AdminTemplateEdit';
import AdminTemplateReview from './pages/AdminTemplateReview';
import StrategyCreate from './pages/StrategyCreate';
import StrategyEdit from './pages/StrategyEdit';
import StrategyClone from './pages/StrategyClone';
import MyTemplates from './pages/MyTemplates';
import TemplateSubmit from './pages/TemplateSubmit';
import AdminBackup from './pages/AdminBackup';
import AdminLifecycle from './pages/AdminLifecycle';
import AdminConfig from './pages/AdminConfig';
import AdminOverview from './pages/AdminOverview';
import AdminAlerts from './pages/AdminAlerts';
import AdminEntitlementQuality from './pages/AdminEntitlementQuality';
import AdminAuditLogs from './pages/AdminAuditLogs';
import AdminDatasets from './pages/AdminDatasets';
import AdminCategoryPolicyPublish from './pages/AdminCategoryPolicyPublish';
import AdminPointsManagement from './pages/AdminPointsManagement';
import DataCenter from './pages/DataCenter';

// 导入布局组件
import MainLayout from './components/layouts/MainLayout';
import AdminLayout from './components/layouts/AdminLayout';

// 导入路由守卫组件
import AuthPrivateRoute from './components/AuthPrivateRoute';
import AuthAdminPrivateRoute from './components/AuthAdminPrivateRoute';
import ApiStatus from './components/system/ApiStatus';
import PublicLanding from './pages/public/PublicLanding';
import PublicAuth from './pages/public/PublicAuth';
import PublicEmailVerification from './pages/public/PublicEmailVerification';
import PublicPasswordReset from './pages/public/PublicPasswordReset';
import { Terms, Privacy } from './pages/public/PublicLegal';
import HelixWorkspaceLayout from './components/layouts/HelixWorkspaceLayout';
import TestAgent from './pages/TestAgent';
import DevelopmentInProgress from './pages/DevelopmentInProgress';
import SimulatorSessions from './pages/SimulatorSessions';
import useThemePreference from './theme/useThemePreference';

function App() {
  const authToken = useSelector(state => state?.auth?.token);
  useThemePreference();

  useEffect(() => {
    // 可以在此处处理全局初始化或用户状态同步
  }, [authToken]);

  return (
    <div className="App">
      <Routes>
        <Route path="/" element={<PublicLanding />} />
        <Route path="/login" element={<PublicAuth mode="login" />} />
        <Route path="/register" element={<PublicAuth mode="register" />} />
        <Route path="/forgot-password" element={<PublicPasswordReset mode="request" />} />
        <Route path="/reset-password" element={<PublicPasswordReset mode="reset" />} />
        <Route path="/verify-email" element={<PublicEmailVerification />} />
        <Route path="/terms" element={<Terms />} />
        <Route path="/privacy" element={<Privacy />} />
        <Route path="/test-agent" element={<TestAgent />} />
        {/* 管理员路由 */}
        <Route path="/admin" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_OVERVIEW_READ">
            <Navigate to="/admin/overview" replace />
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/overview" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_OVERVIEW_READ">
            <AdminLayout>
              <AdminOverview />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/alerts" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_ALERTS_READ">
            <AdminLayout>
              <AdminAlerts />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/entitlement-quality" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_ENTITLEMENT_QUALITY_READ">
            <AdminLayout>
              <AdminEntitlementQuality />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/datasets" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_DATA_READ">
            <AdminLayout>
              <AdminDatasets />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/audit-logs" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_AUDIT_READ">
            <AdminLayout>
              <AdminAuditLogs />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/users" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_USER_READ">
            <AdminLayout>
              <AdminUsers />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/strategies" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_STRATEGY_READ">
            <AdminLayout>
              <AdminStrategies />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/analytics" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminAnalytics />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/system" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminSystemMonitor />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/categories" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_STRATEGY_CATEGORY_MANAGE">
            <AdminLayout>
              <AdminCategories />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/categories/:categoryId" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_STRATEGY_CATEGORY_MANAGE">
            <AdminLayout>
              <AdminCategoryDetails />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/categories/:categoryId/publish" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_CATEGORY_POLICY_PUBLISH">
            <AdminLayout>
              <AdminCategoryPolicyPublish />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/points" element={
          <AuthAdminPrivateRoute requiredPermissions={['ADMIN_POINTS_ADJUST', 'ADMIN_POINTS_PRICING_MANAGE', 'ADMIN_TEMPLATE_POLICY_MANAGE']}>
            <AdminLayout>
              <AdminPointsManagement />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/points/adjustments" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_POINTS_ADJUST">
            <AdminLayout>
              <AdminPointsManagement />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/points/pricing" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_POINTS_PRICING_MANAGE">
            <AdminLayout>
              <AdminPointsManagement />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/points/template-policy" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_TEMPLATE_POLICY_MANAGE">
            <AdminLayout>
              <AdminPointsManagement />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/points-adjustments" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_POINTS_ADJUST">
            <Navigate to="/admin/points/adjustments" replace />
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/points-pricing" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_POINTS_PRICING_MANAGE">
            <Navigate to="/admin/points/pricing" replace />
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/backup" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_BACKUP_READ">
            <AdminLayout>
              <AdminBackup />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/lifecycle" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_LIFECYCLE_READ">
            <AdminLayout>
              <AdminLifecycle />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        
        {/* 配置管理路由 */}
        <Route path="/admin/config" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminConfig />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        
        {/* 模板管理路由 */}
        <Route path="/admin/templates" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminTemplates />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/templates/reviews" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_TEMPLATE_REVIEW">
            <AdminLayout>
              <AdminTemplateReview />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/template-policy" element={
          <AuthAdminPrivateRoute requiredPermission="ADMIN_TEMPLATE_POLICY_MANAGE">
            <Navigate to="/admin/points/template-policy" replace />
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/templates/create" element={
         <AuthAdminPrivateRoute>
           <AdminLayout>
             <AdminTemplateEdit />
           </AdminLayout>
         </AuthAdminPrivateRoute>
       } />
        <Route path="/admin/templates/:templateId/edit" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminTemplateEdit />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/templates/:templateId/review" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminTemplateReview />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />

        {/* 用户路由 */}
        <Route path="/dashboard" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <>
                <div className="helix-api-status inline-api-status" aria-label="服务连接状态"><ApiStatus /></div>
                <Dashboard />
              </>
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/market" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <Market />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/my-strategies" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <MyStrategies />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/strategy" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <Strategy />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/strategy/create" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <StrategyCreate />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/strategy/edit/:id" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <StrategyEdit />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/strategy/clone" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <StrategyClone />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/strategy/backtest/:strategyId" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <BacktestCreate />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/backtest" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <BacktestCreate />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/backtests" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <BacktestRunList />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/backtests/:runId/result" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <BacktestResultSummary />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/backtests/:runId" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <BacktestRunDetail />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/backtest-comparison" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <BacktestComparison />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/templates" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <StrategyClone />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/my-templates" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <MyTemplates />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/my-templates/new" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <TemplateSubmit />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/batch-backtest" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <DevelopmentInProgress featureName="批量回测" />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/factors" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <FactorResearch />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/alpha-lab" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <DevelopmentInProgress featureName="Alpha 实验室" />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/param-optimize" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <DevelopmentInProgress featureName="参数优化" />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/portfolio" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <DevelopmentInProgress featureName="组合研究" />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/data" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <DataCenter />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/risk" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <DevelopmentInProgress featureName="风险监控" />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/sim" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <SimulatorSessions />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/sim/:sessionId" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <SimulatorSessions />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/data-export" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <DevelopmentInProgress featureName="数据导出" />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/announcements" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <DevelopmentInProgress featureName="系统公告" />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/trading" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <Trading />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/profile" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <Profile />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/security" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <SecurityCenter />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/credits" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <Entitlements />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/faq" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <HelpCenterLayout><FAQ /></HelpCenterLayout>
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/faq/start" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <HelpCenterLayout><GettingStarted /></HelpCenterLayout>
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/faq/indicators" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <HelpCenterLayout><IndicatorGuide /></HelpCenterLayout>
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/faq/expression-builder" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <HelpCenterLayout><ExpressionBuilder /></HelpCenterLayout>
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/faq/glossary" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <HelpCenterLayout><Glossary /></HelpCenterLayout>
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/faq/error-codes" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <HelpCenterLayout><ErrorCodes /></HelpCenterLayout>
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/faq/costs" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <HelpCenterLayout><CostsGuide /></HelpCenterLayout>
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/faq/points" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <HelpCenterLayout><PointsGuide /></HelpCenterLayout>
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />

        {/* 通配符路由 - 确保其他路径都重定向到首页 */}
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </div>
  );
}

export default App;
