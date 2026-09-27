# Helix 自动化验收测试设计

## 目标

建立一套按功能组织、可无人值守执行的正式上线验收测试包。测试结果必须能够回答三个问题：

1. 核心业务是否可用。
2. 权限、积分、状态、结果和数据是否可信。
3. 发布后能否发现故障、恢复服务并完成回滚。

## 目录结构

验收文档放在 `docs/testing/`，自动化脚本放在 `tests/`：

```text
docs/testing/
  README.md
  01-功能验收测试.md
  02-接口与数据契约测试.md
  03-安全与隐私验收.md
  04-性能容量稳定性验收.md
  05-故障恢复备份回滚验收.md
  06-发布门禁与执行说明.md
  cases/*.md

tests/
  acceptance/
  contract/
  performance/
  security/
  runner/
  config/
  run-release-gate.sh
```

## 执行模式

统一入口支持三种模式：

- `quick`：本地快速回归，执行静态检查、Java/前端测试、构建、契约检查和可用的 Worker 单元测试。
- `release`：正式上线门禁，额外要求真实 API 地址、Playwright、Worker、API 冒烟和性能冒烟全部可执行。
- `full`：在 `release` 基础上执行完整 E2E、性能、容器基线和安全检查。

正式模式中，关键依赖缺失必须失败，不能自动跳过。只有 `quick` 模式允许明确记录 `SKIPPED`。

## 自动化套件

| 套件 | 责任 |
|---|---|
| `static` | `git diff --check`、测试配置和敏感文件扫描 |
| `backend-unit` | Java Maven 测试 |
| `frontend-unit` | Jest、TypeScript、Vite 构建 |
| `contract` | OpenAPI 生成文件和 RunSpec、Worker Event、Result Schema |
| `worker-security` | QWeSDK Worker 沙箱测试 |
| `api-smoke` | 健康检查、未认证拒绝、关键 API 基础可达性 |
| `browser-e2e` | Playwright 浏览器验收 |
| `performance-smoke` | API 并发和延迟冒烟 |
| `container-security` | Worker Dockerfile/Compose 基线检查 |

## 结果和门禁

每次运行在 `test-results/release-gate/<run-id>/` 生成：

- `summary.json`
- `summary.md`
- 每个套件的 stdout/stderr
- 失败命令和退出码
- 环境版本和测试配置摘要

发布失败条件：

- 任一 P0 套件失败。
- 正式模式中任一必需依赖缺失。
- 越权成功、重复结算、非法状态迁移或无校验结果成功数量不为零。
- 性能或恢复指标超过文档门槛。

## 依赖策略

不额外依赖 MCP。需要的本地/CI 工具为 Java 21+、Maven、Node/npm、Python 3、Docker、Playwright 浏览器；完整发布扫描还需要 k6、Trivy、Semgrep 或等价工具。脚本会检测工具版本并给出可操作的失败信息。
