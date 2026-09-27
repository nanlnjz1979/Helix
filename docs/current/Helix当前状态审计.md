# Helix 当前状态审计

状态：持续更新  
审计日期：2026-09-25  
审计范围：`/Users/nan/git/Helix` 当前工作区、Java 21 后端、前端、测试 Agent、Release Gate 和相邻 QWeSDK 验收边界

## 0. 2026-09-25 增量复核

本轮完成并验证了回测执行链路中的两个 P0 契约缺口：

- 创建/报价请求现在在 RunSpec 顶层携带 `symbols`；Helix 服务端归一化、去重、限制数量和格式，并将不可变标的范围写入快照；retry 从快照恢复同一范围。
- QWeSDK Worker 只从顶层 RunSpec 读取标的范围并传给现有 ClickHouse Loader；不恢复 `dataset.symbols`，不引入 CSV/本地文件回退。
- Worker 普通策略异常和 Gateway 执行异常现在返回稳定 `errorCode` 的脱敏失败结果；即使 Helix callback 不可用，Gateway 也先持久化失败状态和事件。

本轮验证证据：Helix Java 21 Maven 全量 `453 tests / 0 failures / 0 errors / 0 skipped`；前端 Jest 全量 `51 suites / 249 tests passed`，回测创建页定向 `14/14`；Vite production build 通过；QWeSDK pytest 全量 `114 passed, 1 subtests passed`。前端测试仍输出既有 React `act`、React Router 和 Ant Design 弃用警告，未形成失败。

这些结果证明的是契约、单元和组件层行为，不等同于真实执行环境已上线。真实 ClickHouse、Redis/Celery、Docker Worker、跨服务 HMAC、取消/超时、对象存储和专用业务账号仍需在受控环境完成验收。

## 1. 结论摘要

Helix 的 Java 单体、Web 工作台、认证授权、策略/模板、数据集目录、回测领域模型、积分账本、管理后台和本地自动化测试基础已经形成可持续迭代的产品骨架。当前不能把“代码和单元测试完成”直接等同于“生产执行链路已验收”。

上线前的主要阻断项仍是：真实 Execution Gateway、Redis/Celery、QWeSDK Worker、对象存储、stockdata 目录服务、SMTP/云邮件 provider、专用业务账号和固定数据 fixture。缺少这些依赖时，正式门禁必须记为 `BLOCKED` 或失败，不能以 mock、历史报告或本地 Harness 代替。

## 2. 状态定义

| 状态 | 判定 |
|---|---|
| 已完成 | 代码、契约和对应自动化测试已有证据；若依赖外部系统，另看运行时列 |
| 部分完成 | 主体实现已在位，但真实依赖、切流、容量或浏览器成功链路尚未重新证明 |
| BLOCKED | 当前环境缺少账号、服务、数据、执行器或工具，无法完成验证 |
| 未完成 | 尚未实现，不能作为上线能力承诺 |

## 3. 功能完成度矩阵

| 功能域 | 当前状态 | 已有实现和测试 | 当前缺口 | 上线影响 |
|---|---|---|---|---|
| 认证、会话、MFA、密码找回 | 已完成 | Java 认证、Bearer、会话撤销、设备、MFA、challenge、密码找回和前端状态测试 | 真实 SMTP/云邮件仍待接入 | 邮件找回上线前必须完成 provider 验收 |
| 资源归属与 RBAC | 已完成 | 用户、管理员、策略、回测、日志、结果和产物归属测试；普通用户越权边界已有验收 | 生产账号矩阵需再次执行 | 高风险安全域，正式门禁必须保留 401/403/404 证据 |
| 策略、版本、模板和类别策略 | 已完成 | 策略版本不可变、模板审核/克隆/积分、类别策略发布、typed client、Jest/Java/Chromium | 真实业务账号 fixture 依赖外部准备 | P0 主链需要固定策略版本 fixture |
| 数据集目录、质量和授权 | 部分完成 | V043 生命周期、ready 校验、授权目录、质量摘要、管理员页面、契约和页面测试 | 真实 stockdata、ClickHouse、manifest 签名服务未接入 | 新回测必须阻断未 ready/授权失效数据 |
| 报价、积分、额度和结算 | 部分完成 | HOLD、结算、释放、退款、配额、账单、幂等和失败路径测试 | 真实回测执行后的用量对账需再验收 | 禁止带着未对账的真实扣费链路上线 |
| 回测创建与状态机 | 部分完成 | RunSpec 快照、顶层 `symbols` 冻结与 retry 恢复、创建、取消、重试、结果状态、竞态保护和前端状态测试 | 真实 Worker 事件、实时进度、取消确认和 watchdog 尚未在当前环境执行 | P0，不能由本地单元测试替代 |
| Outbox 与 Execution Gateway | 部分完成 | Outbox、HMAC、时间戳、Payload SHA-256、幂等、失败重试、结构化 Worker 失败持久化和本地 Gateway Harness | 真实 Gateway/Celery/Redis 多实例闭环未验收 | P0，生产开关默认应保持关闭直到完成受控验收 |
| QWeSDK Worker 和容器 | 部分完成 | Worker 安全测试、顶层 `symbols` 校验/传递、结构化失败、固定镜像和容器基线测试 | 真实 Docker、资源限制、网络隔离和 Worker 回调链路待执行 | P0，不能把 Worker 安全单测当作生产隔离证明 |
| 结果、交易、持仓、报告和产物 | 部分完成 | Result Schema、分页、归属、脱敏、artifact 元数据和前端展示测试 | 真实 S3/MinIO、二进制下载、预签名 URL 未验收 | 上线前必须完成对象存储和下载授权验收 |
| 通知与推送 | 部分完成 | 通知查询、已读、页面状态和归属测试 | 生产通知投递、推送 provider 未完成 | 可先只承诺站内通知，不能承诺推送 |
| 管理后台与审计 | 部分完成 | 总览、告警、用户、积分、数据集、生命周期、备份只读、审计和页面测试 | 受控管理员 fixture 尚未在每轮环境注入 | 管理员成功写操作必须使用专用账号并留下审计证据 |
| 前端 Web 工作台 | 已完成 | Jest、TypeScript、Vite build、Playwright 场景和加载/空/错误/无权限状态 | 当前环境未重新完成所有真实点击链路 | 发布前需执行真实后端和浏览器 profile |
| 小程序、App、未冻结设计页 | 未完成 | 仅有文档和原型资料 | 尚未进入当前 Java/Web 交付范围 | 不应列入当前 Web 版本承诺 |
| Mongo 历史迁移与 R8 切流 | 未完成 | 有迁移与切流文档 | 未完成生产数据迁移、双写、灰度和下线 | 不能宣称旧系统已切流完成 |
| 自动测试、日志和受控修复 | 已完成 | Release Gate、Test Agent、规则诊断、日志脱敏、补丁策略、回归和报告已接入 | 修复提供器需由本地环境显式注入；真实运行监控仍依赖日志路径配置 | 默认 report-only；高风险补丁必须人工审查 |

## 4. 当前验证证据

### 2026-09-25 本轮证据

- Helix Java 21：`mvn -q test`，`453 tests / 0 failures / 0 errors / 0 skipped`。
- Helix 前端：`CI=true npm test -- --watchAll=false --runInBand`，`51 suites / 249 tests passed`；回测创建页定向测试 `14/14`。
- Helix 前端构建：`npm run build` 通过；Vite 仅提示产物超过 500 kB 的既有分包优化建议。
- QWeSDK：`.venv/bin/pytest -q`，`114 passed, 1 subtests passed`。

本轮只验证了本地契约和测试替身，没有伪造真实 ClickHouse、Redis/Celery、Docker Worker 或浏览器业务账号的成功结果。

本轮修复前记录的 quick 基线为 8 个套件中 7 个通过、1 个静态扫描失败。失败来自测试夹具中的长字符串 `gateway-ops-test-secret` 被通用规则识别为 secret assignment；已改为短本地 HMAC 夹具值，并增加注释说明其用途。修复后的最新 quick 已为 `8 passed / 0 failed / 0 skipped`，报告为 `test-results/release-gate/2026-08-30T15-16-20-301Z-cdc2ea`。前端 Jest 在不同轮次约 150-198 秒，属于需要持续观察的耗时风险，不等于功能失败。

自动闭环 report-only 已真实执行并为 `PASSED`，报告为 `test-results/auto-repair/2026-08-30T15-20-53-522Z-f4a4d4`；该轮采集 3 份脱敏日志，Agent quick 仍为 `8 passed / 0 failed / 0 skipped`。

本审计之后必须以最新报告为准：

```text
test-results/release-gate/<run-id>/summary.json
test-results/test-agent/<run-id>/summary.json
test-results/auto-repair/<run-id>/summary.json
```

## 5. 上线前剩余工作

1. 在允许本机端口、Docker、Redis 和浏览器访问的受控环境准备专用管理员/普通用户/业务账号、published 策略、ready 数据集和可用积分。
2. 执行 `release` 或 `full`，确认真实 Gateway -> Celery -> Worker -> Java 回调、取消、失败退款、成功结算和结果产物下载。
3. 接入并验证真实对象存储、SMTP/邮件 provider、stockdata 目录服务和 manifest 签名。
4. 对前端 Jest 177 秒耗时做分片、缓存或并行化评估，并记录 p95/p99、错误率和恢复时间。
5. 完成 R8 历史数据迁移、灰度切流、回滚演练和生产观测指标后，才可移除生产开关保护。
