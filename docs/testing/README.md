# Helix 自动化验收测试库

本目录是 Helix 正式上线前的自动化验收测试文档库。测试对象是当前 Java/PostgreSQL 架构及其前端、Execution Gateway、Redis、QWeSDK Worker 和对象存储边界。

## 文档导航

| 文档 | 内容 |
|---|---|
| [01-功能验收测试](01-功能验收测试.md) | 按功能模块定义的 P0/P1 验收用例 |
| [02-接口与数据契约测试](02-接口与数据契约测试.md) | OpenAPI、RunSpec、Worker Event、Result Schema、错误码和幂等 |
| [03-安全与隐私验收](03-安全与隐私验收.md) | 认证、越权、敏感信息、Worker 沙箱和容器基线 |
| [04-性能容量稳定性验收](04-性能容量稳定性验收.md) | 延迟、吞吐、并发、SSE、队列和稳定性 |
| [05-故障恢复备份回滚验收](05-故障恢复备份回滚验收.md) | 依赖故障、重启、备份恢复、切换和回滚 |
| [06-发布门禁与执行说明](06-发布门禁与执行说明.md) | 执行模式、环境变量、报告位置和上线门禁 |
| [07-自动测试与受控修复闭环](07-自动测试与受控修复闭环.md) | 无人值守执行、日志采集、失败诊断、低风险自动修复和回归 |

## 功能用例

- [认证与资源权限](cases/auth.md)
- [策略、版本、模板和类别策略](cases/strategy-template.md)
- [数据集、报价、积分和额度](cases/entitlement-data.md)
- [回测生命周期和执行链路](cases/backtest-execution.md)
- [结果、产物、报告和比较](cases/result-storage.md)
- [通知、管理后台和运维](cases/admin-notification.md)
- [发布、兼容性和灾备](cases/release-operations.md)

## 统一执行入口

```bash
./tests/run-release-gate.sh quick
./tests/run-release-gate.sh release
./tests/run-release-gate.sh full
```

`quick` 适合本地回归；`release` 和 `full` 是正式门禁。正式模式中的关键依赖缺失会失败，不会静默跳过。

无人值守闭环入口：

```bash
./tests/run-auto-repair.sh quick --max-attempts=1
./tests/run-auto-repair.sh quick --auto-repair --max-attempts=2
```

前者只执行并生成报告；后者还需要 `HELIX_REPAIR_PROVIDER` 指向本地可执行修复提供器。没有提供器、依赖缺失或命中高风险路径时，系统会停止并记录 `BLOCKED` 或 `REVIEW_REQUIRED`，不会假装通过。

## 用例字段

每条用例至少包含：

- 用例编号
- 优先级：`P0` 阻止上线，`P1` 必须修复或审批，`P2` 可排期
- 测试层级
- 前置条件和固定夹具
- 自动化入口
- 预期结果
- 发布门禁

## 报告

统一 runner 将报告写入：

```text
test-results/release-gate/<run-id>/
```

报告包括 `summary.json`、`summary.md`、环境版本、每个套件的命令、退出码、标准输出和标准错误。
