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
import Backtest from './pages/Backtest';
import BacktestResult from './pages/BacktestResult';
import Trading from './pages/Trading';
import Profile from './pages/Profile';
import FAQ from './pages/FAQ';
// 导入管理员页面组件
import AdminDashboard from './pages/AdminDashboard';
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
import AdminBackup from './pages/AdminBackup';
import AdminConfig from './pages/AdminConfig';

// 导入布局组件
import MainLayout from './components/layouts/MainLayout';
import AdminLayout from './components/layouts/AdminLayout';

// 导入路由守卫组件
import AuthPrivateRoute from './components/AuthPrivateRoute';
import AuthAdminPrivateRoute from './components/AuthAdminPrivateRoute';
import ApiStatus from './components/system/ApiStatus';
import PublicLanding from './pages/public/PublicLanding';
import PublicAuth from './pages/public/PublicAuth';
import HelixWorkspaceLayout from './components/layouts/HelixWorkspaceLayout';

function App() {
  const authToken = useSelector(state => state?.auth?.token);

  useEffect(() => {
    // 可以在此处处理全局初始化或用户状态同步
  }, [authToken]);

  return (
    <div className="App">
      <Routes>
        <Route path="/" element={<PublicLanding />} />
        <Route path="/login" element={<PublicAuth mode="login" />} />
        <Route path="/register" element={<PublicAuth mode="register" />} />
        {/* 管理员路由 */}
        <Route path="/admin" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminDashboard />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/users" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminUsers />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/strategies" element={
          <AuthAdminPrivateRoute>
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
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminCategories />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/categories/:categoryId" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminCategoryDetails />
            </AdminLayout>
          </AuthAdminPrivateRoute>
        } />
        <Route path="/admin/backup" element={
          <AuthAdminPrivateRoute>
            <AdminLayout>
              <AdminBackup />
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
              <BacktestResult />
            </HelixWorkspaceLayout>
          </AuthPrivateRoute>
        } />
        <Route path="/backtest" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <Backtest />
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
        <Route path="/faq" element={
          <AuthPrivateRoute>
            <HelixWorkspaceLayout>
              <FAQ />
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
