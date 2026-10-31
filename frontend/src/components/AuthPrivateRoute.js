import React from 'react';
import { useSelector } from 'react-redux';
import { Navigate, useLocation } from 'react-router-dom';
import { getAccessToken, looksLikeAccessToken } from '../services/authSession';

// 受保护的用户路由守卫
// 使用方式：
// <AuthPrivateRoute requireAuth>
//   {children}
// </AuthPrivateRoute>
// 当 requireAuth 为 false 时，无需登录也可访问（用于首页等），否则需登录
const AuthPrivateRoute = ({ children, requireAuth = true }) => {
  const auth = useSelector(state => state?.auth);
  const location = useLocation();

  const reduxToken = looksLikeAccessToken(auth?.token) ? auth.token : null;
  const token = getAccessToken() || reduxToken;

  // 不要求登录，直接放行
  if (!requireAuth) {
    return children;
  }

  // 需要登录但没有有效令牌，跳转到登录页
  if (!token) {
    return <Navigate to="/login" state={{ from: location }} replace />;
  }

  let user = auth?.user;
  if (!user) {
    try {
      user = localStorage.getItem('user') ? JSON.parse(localStorage.getItem('user')) : null;
    } catch (error) {
      user = null;
    }
  }

  // 管理员的个人投研接口按人员类别策略会返回 403，应回到运营总览。
  if (user?.role === 'admin') {
    return <Navigate to="/admin/overview" replace />;
  }

  // 已登录，放行
  return children;
};

export default AuthPrivateRoute;