# R5-06 验收记录

## 范围

回测运行详情页接入 Java `GET /api/v1/backtests/{runId}/events` 的可恢复 SSE：带认证请求头读取 `snapshot` 和有序事件，保存最后事件 ID，断线重连时发送 `Last-Event-ID`，终态关闭流；REST 刷新、取消和重试保持不变。

## 实现

- `frontend/src/hooks/useBacktestEventStream.js`：SSE 帧解析、跨 chunk 缓冲、认证头、断点恢复、退避重连和终态清理。
- `frontend/src/pages/BacktestRunDetail.js`：连接状态标签、断线提示、snapshot/事件状态合并。
- `frontend/src/hooks/useBacktestEventStream.test.js`、`frontend/src/pages/BacktestRunDetail.test.js`：事件解析、Last-Event-ID、403 停止、页面状态和既有取消/重试回归。
- `docs/current/api/openapi.yaml`：补充 SSE 语义、认证/断点头、401/404 和完整事件类型枚举。

## 验证命令

本阶段新鲜输出：

```bash
JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home \
  PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH \
  mvn -q -f backend/pom.xml test
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run build
ruby -e 'require "yaml"; YAML.load_file("docs/current/api/openapi.yaml"); puts "openapi yaml ok"'
git diff --check
```

- Java：140 tests，0 failures，0 errors。
- 前端：13 suites，52 tests，全部通过。
- 构建成功；已有 ESLint、Browserslist 和 bundle size 警告未作为本阶段阻断项。
- OpenAPI YAML 输出 `openapi yaml ok`，`git diff --check` 通过。

## 浏览器验收

计划使用 `http://127.0.0.1:3001`：进入回测、打开运行详情，观察实时连接标签；点击刷新；在失败/超时/取消任务上点击重试，在活动任务上点击取消；模拟后端不可用或断线时确认页面显示重连/错误提示且不把任务状态改为失败。

本轮未完成浏览器点击验收：当前进程虽然由 `lsof` 显示监听 3001/8081，但沙箱内 HTTP 检查无法连接；重启这两个既有 PID 的权限申请被拒绝；In-app Browser 访问本地目标也被自动审查阻止。没有可授权且成功的 Run，因此真实 PostgreSQL 成功链路和浏览器 SSE 成功回放不能宣称已覆盖。自动化测试覆盖了同等事件解析、断点恢复、403 停止、终态关闭和运行详情交互。
