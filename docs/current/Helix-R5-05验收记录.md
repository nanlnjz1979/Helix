# R5-05 验收记录

日期：2026-08-14

## 自动化验证

- Java：`mvn -q -f backend/pom.xml test`，140 tests，0 failures，0 errors。
- 前端：`CI=true npm --prefix frontend test -- --watchAll=false --runInBand`，12 suites，47 tests，全部通过。
- 构建：`npm --prefix frontend run build`，成功。
- 契约与格式：OpenAPI YAML 解析通过，`git diff --check` 通过。

## 浏览器点击验证

使用 Codex In-app Browser 访问 `http://127.0.0.1:3001`：

1. 点击“回测”，确认进入 `/backtest`，页面显示 Java API 和目录不可用错误状态。
2. 点击“回测比较”，输入左右相同的 `bt_left`，点击“开始比较”，看到“请输入两个不同的回测 ID”。
3. 将右侧改为 `bt_right` 再点击“开始比较”，看到后端失败提示和“重试”按钮。

结果页数据质量告警的真实成功/展开路径未完成：当前环境没有可用 PostgreSQL 数据库和已授权、已成功的 Run，页面无法进入结果成功态。该限制不影响单测和前端页面逻辑测试，不能将其记为真实数据库 E2E 通过。

## 服务状态

检查时 3001 和 8081 已有监听进程，前端可在浏览器打开。为了不终止未知的用户进程，本次保留现有进程并通过页面刷新验证；Java 服务完整启动仍受 PostgreSQL `Operation not permitted` 连接限制。
