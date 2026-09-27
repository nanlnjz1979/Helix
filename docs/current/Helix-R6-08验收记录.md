# Helix R6-08 验收记录：产物生命周期清理只读状态面板

## 范围

R6-08 新增 `/admin/lifecycle` 只读管理页面和 `GET /api/v1/admin/lifecycle/overview`。V023 保存生命周期策略、清理运行、产物摘要和活动告警投影；权限为 `ADMIN_LIFECYCLE_READ`。本阶段不提供删除、清理触发、策略编辑、对象存储访问或 Docker/Redis/Celery 写操作。

## 交付内容

- Java：V023 Flyway、生命周期 DTO、JDBC Repository、Service、权限控制器和统一不可用错误。
- React：生命周期状态页、API client、管理后台路由和菜单入口。
- 契约：OpenAPI 路径及 `AdminLifecycleOverview` 嵌套 schema。
- 测试：Java 控制器/服务/JDBC 定向测试，React 页面/client 定向测试，空状态、403 和重试覆盖。

## 测试证据

- Java 全量：186 个测试通过。
- 前端全量：21 个测试套件、80 个测试通过。
- 前端生产构建退出码 0；保留既有 ESLint、Browserslist 和 bundle size 警告。
- 最新 Java 包启动于 `http://127.0.0.1:8082`；React 启动于 `http://127.0.0.1:3002`。
- `/health/live`、`/health/ready` 均返回 200；未认证生命周期接口返回 401 `AUTHENTICATION_REQUIRED`。
- Flyway V023 在服务启动时完成迁移，默认投影策略可读取。

## 浏览器点击验收

- 未登录访问 `/admin/lifecycle`：跳转 `/login`，显示登录表单。
- 普通用户登录后访问 `/admin/lifecycle`：被管理路由守卫拦截并回到 `/dashboard`。
- 普通用户点击“回测”：进入 `/backtest`，策略/数据目录无权限时显示明确告警并禁用报价/提交按钮。
- 生命周期页面的管理员成功态未使用真实管理员账号在浏览器中宣称通过；页面完整/空/403/重试和无破坏性按钮由 React 测试覆盖，服务端权限由控制器测试覆盖。

## 已知边界

V023 是运维流水线写入的状态投影，不是清理执行引擎。真实对象存储扫描、删除审批、孤儿文件清理和跨库对账属于后续运维编排接入。
