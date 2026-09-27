# Helix R7-16 验收记录

更新时间：2026-08-15

## 1. 本轮范围

本轮完成 Helix Java 21 LTS 运行标准化，并验证前后端真实集成链路：

- 安装 Temurin 21.0.12 arm64 到用户级 JDK 目录。
- Helix 使用项目专用 `scripts/helix-java21.sh`，不修改系统默认 `JAVA_HOME`。
- VS Code Java 语言服务、运行时和后端调试入口固定到 Java 21。
- 保留其他项目使用 Java 11 的能力。

## 2. 变更文件

- `scripts/helix-java21.sh`
- `.vscode/settings.json`
- `.vscode/launch.json`
- `docs/current/Helix-当前状态交接.md`

JDK 安装路径：`/Users/nan/Library/Java/JavaVirtualMachines/temurin-21/Contents/Home`。

## 3. 验收结果

- `./scripts/helix-java21.sh java -version`：Temurin `21.0.12 LTS`。
- 未设置包装脚本的普通终端 `java -version`：仍为 Java 11，未修改全局环境。
- `./scripts/helix-java21.sh mvn -q -f backend test`：退出码 0。
- 前端 Jest：28 suites / 140 tests 通过。
- TypeScript 类型检查、Vite 生产构建：通过。
- `git diff --check`：通过。

## 4. 重启与集成验收

- Java：`http://127.0.0.1:8082`，PID `45933`，JVM `21.0.12`。
- Vite：`http://127.0.0.1:3002`，PID `45921`。
- `/health/live`：HTTP `200`。
- `/health/ready`：HTTP `200`。
- 前端 `/`：HTTP `200`。
- 后端启动日志确认 PostgreSQL 连接成功，Flyway schema `025` 已是最新。

执行真实浏览器测试：

```bash
HELIX_E2E_CHECK_BACKEND=true \
./frontend/node_modules/.bin/playwright test \
  --config=frontend/playwright.config.cjs
```

结果：Playwright Chromium `7 passed (4.3s)`。真实点击覆盖注册、登录/注册切换、通知中心、策略列表与策略总览、模板克隆入口、回测创建与目录重试、回测运行列表、积分流水、退出登录，以及结果/运行详情深层路由硬刷新和未认证重定向。

## 5. 保持开放范围

本轮不改变业务 API、数据库迁移、积分/权限语义或回测执行器。真实 Gateway/Celery、多实例 Pub/Sub、对象存储下载、R8 历史迁移切流、微信身份、小程序/App 和未冻结 Figma 页面仍未完成。
