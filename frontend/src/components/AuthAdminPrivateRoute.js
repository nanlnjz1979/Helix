import React from 'react';
import { useSelector } from 'react-redux';
import { Navigate, useLocation } from 'react-router-dom';

// 管理员路由守卫。角色和权限只用于前端导航体验，后端接口仍是最终授权边界。
const AuthAdminPrivateRoute = ({ children, requiredPermission, requiredPermissions }) => {
  const auth = useSelector(state => state?.auth);
  const location = useLocation();

  const token = auth?.token || localStorage.getItem('token');
  let cachedUser = null;
  try {
    cachedUser = localStorage.getItem('user') ? JSON.parse(localStorage.getItem('user')) : null;
  } catch (error) {
    cachedUser = null;
  }
  const user = auth?.user || cachedUser;

  // 未登录，跳转到登录页
  if (!token) {
    return <Navigate to="/login" state={{ from: location }} replace />;
  }

  // 已登录但不是管理员，跳转到首页
  if (!user || user.role !== 'admin') {
    return <Navigate to="/" replace />;
  }

  if (requiredPermission && (!Array.isArray(user.permissions) || !user.permissions.includes(requiredPermission))) {
    return <Navigate to="/" replace />;
  }

  if (requiredPermissions?.length && !requiredPermissions.some(permission => user.permissions?.includes(permission))) {
    return <Navigate to="/" replace />;
  }

  // 管理员用户，放行
  return children;
};

export default AuthAdminPrivateRoute;
