// 仅用于本地渲染页面截图：按 ?page= 选择要挂载的页面。
import React from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { ConfigProvider, theme as antdTheme } from 'antd';
import { Provider } from 'react-redux';
import store from '../store';
import MyStrategies from '../pages/MyStrategies';
import Strategy from '../pages/Strategy';
import BacktestCreate from '../pages/BacktestCreate';
import BacktestRunList from '../pages/BacktestRunList';
import BacktestRunDetail from '../pages/BacktestRunDetail';
import Profile from '../pages/Profile';
import StrategyClone from '../pages/StrategyClone';
import StrategyCreate from '../pages/StrategyCreate';
import StrategyEdit from '../pages/StrategyEdit';
import AdminOverview from '../pages/AdminOverview';
import AdminAuditLogs from '../pages/AdminAuditLogs';
import AdminDatasets from '../pages/AdminDatasets';
import AdminSystemMonitor from '../pages/AdminSystemMonitor';
import AdminAnalytics from '../pages/AdminAnalytics';
import AdminBackup from '../pages/AdminBackup';
import AdminTemplates from '../pages/AdminTemplates';
import AdminLifecycle from '../pages/AdminLifecycle';
import AdminCategories from '../pages/AdminCategories';
import AdminCategoryDetails from '../pages/AdminCategoryDetails';
import AdminTemplateReview from '../pages/AdminTemplateReview';
import TemplateSubmit from '../pages/TemplateSubmit';
import MyTemplates from '../pages/MyTemplates';
import AdminStrategies from '../pages/AdminStrategies';
import AdminUsers from '../pages/AdminUsers';
import BacktestResultSummary from '../pages/BacktestResultSummary';
import AdminLayout from '../components/layouts/AdminLayout';
import HelixWorkspaceLayout from '../components/layouts/HelixWorkspaceLayout';
import PublicAuth from '../pages/public/PublicAuth';
import PublicPasswordReset from '../pages/public/PublicPasswordReset';
import { Terms, Privacy } from '../pages/public/PublicLegal';
import PublicLanding from '../pages/public/PublicLanding';
import DevelopmentInProgress from '../pages/DevelopmentInProgress';
import SecurityCenter from '../pages/SecurityCenter';
import HelpCenterLayout from '../pages/help/HelpCenterLayout';
import Glossary from '../pages/help/Glossary';
import ErrorCodes from '../pages/help/ErrorCodes';
import PointsGuide from '../pages/help/PointsGuide';
import CostsGuide from '../pages/help/CostsGuide';
import ExpressionBuilder from '../pages/help/ExpressionBuilder';
import GettingStarted from '../pages/help/GettingStarted';
import SwCongestion from '../pages/SwCongestion';
import '../index.css';
// 令牌文件也要引：产品入口 index.js 引了，预览入口漏了的话页面会全部退回
// fallback 浅色值——暗色预览下抽屉（portal 出去的）读不到 --hx-* 变量，
// 排查时很难想到是预览入口缺 import。
import '../theme/tokens.css';

const params = new URLSearchParams(window.location.search);
const dark = params.get('theme') === 'dark';
// ?layout=1 时套上真实外壳，用来核对侧栏/顶栏（含登录身份）
const withLayout = params.get('layout') === '1';
if (dark) {
  window.localStorage.setItem('helix-theme', 'dark');
}

const PAGES = {
  mystrategies: MyStrategies,
  swcongestion: SwCongestion,
  mytemplates: MyTemplates,
  strategy: Strategy,
  backtestcreate: BacktestCreate,
  backtestruns: BacktestRunList,
  backtestrundetail: BacktestRunDetail,
  profile: Profile,
  templateclone: StrategyClone,
  strategycreate: StrategyCreate,
  strategyedit: StrategyEdit,
  adminoverview: () => <AdminLayout><AdminOverview /></AdminLayout>,
  adminauditlogs: () => <AdminLayout><AdminAuditLogs /></AdminLayout>,
  datasets: () => <AdminLayout><AdminDatasets /></AdminLayout>,
  adminmonitor: () => <AdminLayout><AdminSystemMonitor /></AdminLayout>,
  adminanalytics: () => <AdminLayout><AdminAnalytics /></AdminLayout>,
  adminbackup: () => <AdminLayout><AdminBackup /></AdminLayout>,
  adminstrategies: () => <AdminLayout><AdminStrategies /></AdminLayout>,
  adminusers: () => <AdminLayout><AdminUsers /></AdminLayout>,
  backtestresult: () => <BacktestResultSummary />,
  admintemplates: () => <AdminLayout><AdminTemplates /></AdminLayout>,
  adminlifecycle: () => <AdminLayout><AdminLifecycle /></AdminLayout>,
  admincategories: () => <AdminLayout><AdminCategories /></AdminLayout>,
  admincategorydetails: () => <AdminLayout><AdminCategoryDetails /></AdminLayout>,
  admintemplatereview: () => <AdminLayout><AdminTemplateReview /></AdminLayout>,
  templatesubmit: TemplateSubmit,
  login: PublicAuth,
  landing: PublicLanding,
  devprogress: () => <DevelopmentInProgress featureName="风险监控" />,
  security: SecurityCenter,
  glossary: () => <HelpCenterLayout><Glossary /></HelpCenterLayout>,
  errorcodes: () => <HelpCenterLayout><ErrorCodes /></HelpCenterLayout>,
  pointsguide: () => <HelpCenterLayout><PointsGuide /></HelpCenterLayout>,
  costs: () => <HelpCenterLayout><CostsGuide /></HelpCenterLayout>,
  expressionbuilder: () => <HelpCenterLayout><ExpressionBuilder /></HelpCenterLayout>,
  gettingstarted: () => <HelpCenterLayout><GettingStarted /></HelpCenterLayout>,
  register: () => <PublicAuth mode="register" />,
  forgotpassword: PublicPasswordReset,
  terms: Terms,
  privacy: Privacy
};
const pageKey = params.get('page');
// 管理后台页面靠 localStorage.user 决定侧栏，补一份带权限的管理员身份。
if (pageKey === 'adminoverview' || pageKey === 'adminauditlogs' || pageKey === 'datasets' || pageKey === 'adminmonitor' || pageKey === 'adminanalytics' || pageKey === 'adminbackup' || pageKey === 'admintemplates' || pageKey === 'admincategories' || pageKey === 'admincategorydetails' || pageKey === 'adminstrategies' || pageKey === 'admintemplatereview' || pageKey === 'adminlifecycle' || pageKey === 'adminusers') {
  window.localStorage.setItem('user', JSON.stringify({
    id: 'usr_admin', role: 'admin', username: '管理员',
    permissions: ['ADMIN_OVERVIEW_READ', 'ADMIN_ALERTS_READ', 'ADMIN_ENTITLEMENT_QUALITY_READ', 'ADMIN_DATA_READ', 'ADMIN_AUDIT_READ', 'ADMIN_BACKUP_READ', 'ADMIN_BACKUP_OPERATE', 'ADMIN_BACKUP_POLICY_MANAGE', 'ADMIN_LIFECYCLE_POLICY_MANAGE', 'ADMIN_LIFECYCLE_READ', 'ADMIN_CATEGORY_POLICY_PUBLISH', 'ADMIN_STRATEGY_CATEGORY_MANAGE', 'ADMIN_TEMPLATE_REVIEW', 'ADMIN_TEMPLATE_TYPE_MANAGE', 'ADMIN_USER_READ', 'ADMIN_POINTS_ADJUST']
  }));
}
const Page = PAGES[pageKey] || MyStrategies;
// 公开页自带满屏背景与布局，不能再套工作区画布；管理后台自带 AdminLayout。
const BARE_PAGES = new Set(['login', 'register', 'forgotpassword', 'landing', 'terms', 'privacy', 'adminoverview', 'adminauditlogs', 'datasets', 'adminmonitor', 'adminanalytics', 'adminbackup', 'admintemplates', 'admincategories', 'admincategorydetails', 'adminstrategies', 'admintemplatereview', 'adminusers']);
const bare = BARE_PAGES.has(pageKey);
// 详情页要从路由读 :categoryId，所以给它一条带参数的初始路径；其余页面走通配。
const initialPath = pageKey === 'admincategorydetails' ? '/admin/categories/sc_demo'
  : pageKey === 'strategyedit' ? '/strategy/edit/st_1'
  : pageKey === 'backtestresult' ? '/backtest-result/bt_rev_3'
  : pageKey === 'backtestrundetail' ? '/backtests/bt_rev_3'
  : '/';

createRoot(document.getElementById('root')).render(
  <ConfigProvider theme={{ algorithm: dark ? antdTheme.darkAlgorithm : antdTheme.defaultAlgorithm }}>
    <Provider store={store}>
    <MemoryRouter initialEntries={[initialPath]}>
      {bare ? (
        <Routes>
          <Route path="/admin/categories/:categoryId" element={<Page />} />
          <Route path="*" element={<Page />} />
        </Routes>
      ) : pageKey === 'strategyedit' ? (
        <HelixWorkspaceLayout>
          <Routes>
            <Route path="/strategy/edit/:id" element={<Page />} />
            <Route path="*" element={<Page />} />
          </Routes>
        </HelixWorkspaceLayout>
      ) : withLayout ? (
        <HelixWorkspaceLayout><Page /></HelixWorkspaceLayout>
      ) : (
        <div
          className={dark ? 'helix-workspace workspace-theme-dark' : 'helix-workspace'}
          style={{
            minHeight: '100vh',
            height: 'auto',
            display: 'block',
            overflow: 'visible',
            background: dark ? '#0b1114' : '#E8EDF2',
            padding: '28px 32px 48px'
          }}
        >
          <Routes>
            <Route path="/backtest-result/:runId" element={<Page />} />
            <Route path="/backtests/:runId" element={<Page />} />
            <Route path="*" element={<Page />} />
          </Routes>
        </div>
      )}
    </MemoryRouter>
    </Provider>
  </ConfigProvider>
);
