# Helix 自动测试与受控修复闭环设计

## 目标

建立一条可无人值守执行、可审计、不会假绿的 Helix 自动验证闭环：

```text
环境预检 -> 测试执行 -> 日志归档 -> 失败诊断 -> 风险判断
         -> 低风险补丁 -> 受影响测试 -> 快速回归 -> 结果报告
```

系统需要明确区分：

- `PASSED`：测试实际执行并通过。
- `FAILED`：测试实际执行但失败。
- `BLOCKED`：因为账号、服务、数据、执行器或工具依赖缺失而没有完成验证。
- `SKIPPED`：仅允许在非严格 profile 中跳过非关键套件。

## 当前基础

项目已有 Java Maven、前端 Jest/TypeScript/Vite、Playwright、JSON Schema、
安全扫描、性能冒烟、QWeSDK Worker 安全检查、Release Gate、Test Agent、失败诊断
和脱敏报告。新增设计复用这些入口，不另起一套测试框架。

## 组件

### 1. 系统级闭环入口

新增一个 Node.js CLI，负责：

- 读取 profile 和最大修复次数。
- 调用现有 Test Agent/Release Gate。
- 记录每次尝试的测试报告和服务日志。
- 从失败报告中生成脱敏修复上下文。
- 调用可选的本地修复提供器生成统一 diff。
- 通过修复策略检查后才允许应用补丁。
- 重新执行受影响测试和 quick 回归。
- 对失败修复执行反向补丁，保留证据并停止。

默认不启用自动修复；必须显式传入 `--auto-repair` 且配置修复提供器。

### 2. 日志采集

测试子进程的 stdout/stderr 继续由 Release Gate 保存。系统级入口额外支持
采集本地日志文件：

- `HELIX_LOG_FILES`：逗号分隔的本地日志路径。
- 每轮保存日志快照，不读取远程 URL，不打印敏感环境变量。
- 所有日志在写入报告前经过已有脱敏器。

服务启动和停止不由测试器猜测或强制杀进程。真实环境由部署脚本或 CI 启动；
测试器只做健康检查和可选日志采集，避免误停用户正在使用的服务。

### 3. 修复提供器协议

修复提供器从标准输入接收 JSON：

```json
{
  "attempt": 1,
  "profile": "quick",
  "failures": [
    {
      "suiteId": "frontend-unit",
      "category": "UNIT_TEST_FAILURE",
      "message": "..."
    }
  ],
  "logs": ["..."],
  "changedFiles": ["frontend/src/pages/Example.js"]
}
```

标准输出必须是 JSON：

```json
{
  "status": "PATCH_READY",
  "summary": "修复错误状态下的页面渲染",
  "patch": "diff --git a/... b/..."
}
```

允许的状态为 `PATCH_READY`、`NO_FIX`、`BLOCKED`。任何无法解析的输出都视为
`BLOCKED`，不会尝试执行字符串命令或解释任意脚本。

### 4. 修复风险策略

自动应用补丁前必须同时满足：

- 补丁是有效 unified diff，`git apply --check` 通过。
- 变更文件位于仓库根目录内。
- 没有修改测试断言来掩盖生产失败。
- 没有修改门禁、敏感配置或安全边界。
- 变更文件不命中高风险保护目录。
- 应用补丁后受影响测试和 quick 回归都通过。

高风险保护范围：

- `AGENTS.md`、`.github/`
- `backend/src/main/resources/db/migration/`
- `backend/src/main/java/com/helix/quant/auth/`
- `backend/src/main/java/com/helix/quant/entitlement/`
- `backend/src/main/java/com/helix/quant/backtest/`
- `frontend/src/services/`、`frontend/src/store/`
- `docs/current/api/`
- `QWeSDK/`、Worker/Docker/容器安全相关文件

命中保护范围时只输出补丁建议，不自动应用。认证、权限、积分、状态机、
Outbox/回调幂等、数据库迁移和 Worker 安全必须人工审查。

## 测试策略

### 快速循环

每轮自动执行：

1. 静态检查。
2. Java 单元测试。
3. 前端 Jest、类型检查和构建。
4. 契约测试。
5. Test Agent/Release Gate 单元测试。

### 严格门禁

在 `release`/`full` 中继续要求：

- 运行时健康和版本一致性。
- 真实 API、管理员和业务账号。
- Playwright 浏览器验收。
- 性能、安全、容器和 Worker 检查。
- 依赖缺失必须 `BLOCKED` 或失败，不能假绿。

### 修复后验证

- 首先重跑失败套件。
- 然后重跑 `quick`。
- 只有所有关键套件通过，修复尝试才记为 `ACCEPTED`。
- 达到最大尝试次数、无修复提供器、补丁不安全或回归失败时停止。

## 报告

每次闭环写入：

```text
test-results/auto-repair/<run-id>/
  summary.json
  summary.md
  attempts/<n>/
    agent/
    logs/
    diagnosis.json
    repair-request.json
    repair-response.json
    patch.diff
    validation.json
```

报告必须包含代码 commit、profile、尝试次数、每个套件状态、失败分类、
日志路径、补丁摘要、风险决策、回归结果和最终状态。所有输出都要脱敏。

## 明确边界

- 自动测试不能证明外部执行器、Docker、Redis、对象存储或真实账号可用，
  除非这些依赖在当前环境中实际完成验证。
- 自动修复不能通过修改测试、放宽安全校验、跳过关键套件或伪造 fixture
  来取得通过。
- 任何高风险修复必须停在 `BLOCKED`/`REVIEW_REQUIRED`，等待人工确认。
