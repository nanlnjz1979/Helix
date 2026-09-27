# Helix R7-04 验收记录

状态：已完成

## 交付内容

- `typedBacktestClient` 覆盖结果、账单、资源用量、交易、持仓、报告和质量接口。
- `BacktestResultSummary.tsx` 移除 `@ts-nocheck`，主结果和辅助读取均使用 typed client。
- 修复全局隐藏 `LoginModal` 在恢复登录态时无条件导航 `/dashboard` 的副作用，避免深层结果路由被覆盖。
- 新增 `LoginModal.test.js` 回归测试，以及 Playwright 深层路由测试：登录态直接导航、硬刷新保持 URL、未登录重定向。

## 根因与修复

`index.js` 启动时恢复 localStorage 用户后，隐藏的全局 `LoginModal` 也会观察到 `isAuthenticated=true`。原 effect 没有检查 `visible`，因此在 100ms 延时后调用 `navigate('/dashboard')`。修复将该副作用限制为 `visible && isAuthenticated && user && !messageShown`，不改变用户主动登录后的导航。

## 浏览器验收

| 场景 | 结果 |
|---|---|
| 已登录直接访问 `/backtests/bt_1/result` | 通过，URL 保持深层结果路由 |
| 已登录执行 `page.reload()` | 通过，URL 仍为深层结果路由 |
| 未登录直接访问结果路由 | 通过，重定向到 `/login` |

结果接口对新注册的普通账号返回 403 是预期的资源权限结果；它不会再触发工作台导航。测试使用真实 Bearer access token 和本地 Java API，不伪造成功回测结果。
