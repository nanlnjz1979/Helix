import React from 'react';
import { Navigate } from 'react-router-dom';

// 保留旧地址兼容性，管理员模板编辑统一从模板管理页进入审核/查看流程。
export default function AdminTemplateEdit() {
  return <Navigate to="/admin/templates" replace />;
}
