# Helix R7-21 验收记录

更新时间：2026-08-15

## 本轮目标

解除 R7-20 发布门禁中的 QWeSDK `latest` 镜像风险，并重新验证 Helix 的 Java 21 后端、Vite 前端、API、性能和真实 Chromium 点击链。R7-21 不改变 Helix API、数据库字段、积分规则、回测状态机或 QWeSDK Worker 业务协议。

## 实现内容

- QWeSDK `docker/docker-compose.yml` 默认 Worker 镜像固定为 `qwesdk:1.0.3`。
- QWeSDK `docker/docker-compose.runtime.yml`、`docker/qwesdk-runtime.env`、`docker/deploy_qwesdk.sh` 和 `build_qwesdk_package.sh` 统一使用 `qwesdk:1.0.3` 默认值，并保留 `QWESDK_IMAGE` 显式覆盖能力。
- 版本 `1.0.3` 与 `/Users/nan/git/QWeSDK/pyproject.toml` 的 QWeSDK 版本一致。
- `tests/security/check-container-baseline.test.mjs` 增加默认镜像精确版本断言，并调用容器安全基线脚本回归。

## 安全基线验证

以下验证已通过：

```text
node --test tests/security/check-container-baseline.test.mjs
1 test passed, 0 failed

QWESDK_DIR=/Users/nan/git/QWeSDK node tests/security/check-container-baseline.mjs
CONTAINER BASELINE PASSED

git diff --check
Helix 和 QWeSDK 相关改动无空白错误
```

Worker 安全测试覆盖非 root、只读根文件系统、能力限制、资源限制、临时目录和任务执行边界；上一轮 release gate 结果为 10/10 通过，本轮固定镜像后由完整门禁重新执行。

## 重启与集成验证

服务必须使用 Helix 专用 Java 21 脚本启动，并保持固定端口：

- 后端：`http://127.0.0.1:8082`
- 前端：`http://127.0.0.1:3002`
- Java：Temurin 21.0.12；不修改系统默认 Java 11
- 数据库：本地 PostgreSQL，Flyway schema `025`

最终验证记录：

- 重启后 Java PID `58157`、Vite PID `58017`；两个进程分别监听 `8082`、`3002`。
- `/health/live`、`/health/ready` 和前端 `/` 均返回 HTTP `200`。
- `full` 报告 `test-results/release-gate/2026-08-15T05-00-35-086Z-ebe884`：12/12 通过，0 失败，0 跳过。
- `release` 报告 `test-results/release-gate/2026-08-15T05-03-13-863Z-217fde`：12/12 通过，0 失败，0 跳过。
- 最终 `quick` 报告 `test-results/release-gate/2026-08-15T05-06-14-551Z-e1c8ca`：8/8 通过，0 失败，0 跳过。
- API 冒烟：4/4 通过，包含健康、认证和未认证日志访问拒绝。
- 性能冒烟：50 请求、并发 10、错误率 0，P50 `6.19ms`、P95 `49.19ms`、P99 `64.64ms`。
- 前端 Jest：28 suites / 143 tests 通过；TypeScript 类型检查和 Vite 生产构建通过。
- 真实 Chromium：7/7 通过，覆盖 API 健康、未认证日志拒绝、游客登录/注册切换、注册后工作区点击主链、结果/运行详情深层路由硬刷新和未认证重定向。

## 范围边界

本轮仍未完成真实 Gateway/Celery、多实例 Pub/Sub、对象存储下载授权链路、R8 历史迁移切流、微信身份、邮箱验证、找回密码、设备管理和通知生产推送。这些事项不作为 R7-21 的完成条件。

## 结论

固定版本镜像配置已经满足容器安全基线的版本约束。重启后的 `release/full` 门禁、API/性能冒烟和 Chromium 7 项点击回归均已通过，R7-21 发布门禁出口关闭。
