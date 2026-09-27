# ADR-002：Java API 与 Celery 之间使用 Execution Gateway

状态：已确认，R8-01 真实回测接入基线

## 背景

Celery 的投递、序列化、撤销和 QWeSDK 适配属于 Python 运行时边界。让 Java API 直接连接 Celery Broker 会扩大安全边界，并使 Java 依赖 Python/Celery 私有协议。

## 决策

Java API 只通过内网 HTTPS 调用 Execution Gateway。Gateway 是唯一 Celery Producer，负责投递 tasks.run_backtest、请求取消，并将 Worker 标准事件和结果回调给 Java 内部接口。

生产内部调用使用 mTLS 和请求签名。Java 负责用户鉴权、Run 状态、积分和审计；Gateway 不接受用户 JWT，不提供公网业务 API。

## 后果

- Java 与 Python 运行时边界清晰，Celery Broker 可限制为内网访问。
- Gateway 成为需要独立健康检查、限流、审计和版本管理的运行单元。
- RunSpec、事件和结果契约必须版本化并有幂等策略。

## R8 第一版落地边界

R8 第一版把现有的 Outbox、Java Gateway Client、内部回调接口和 QWeSDK Worker 串成一条可运行的本地闭环，采用 Java 21 + 本地 Execution Gateway + Redis/Celery + QWeSDK Docker Worker。第一版只支持：

- Python 日线策略；
- QWeSDK `TraderV2` 回测引擎；
- ClickHouse 只读数据对象；版本化 Manifest 固定数据集表映射；
- Docker 非 root Worker、独立任务目录和既有 CPU/内存/进程/输出/超时/取消限制；
- 小结果写入 PostgreSQL，完整日志和大结果继续沿用 artifact/object storage 边界。

第一版不接入 Kubernetes、Tick、实盘、复杂第三方依赖和生产云对象存储切流。真实生产扩展必须在第一版协议和黄金用例稳定后单独评审。

## 端到端数据流

1. Java 在同一事务内保存不可变回测请求快照、积分 `HOLD`、配额租约和 `BACKTEST_SUBMIT_REQUESTED` Outbox。
2. Outbox Publisher 调用 Gateway；Gateway 校验 HMAC、时间戳、请求 ID、Payload SHA-256 和幂等键，只投递白名单任务 `tasks.run_backtest`。
3. Gateway 将完整 RunSpec 投递 Redis/Celery，并把 `gatewayRequestId`、`celeryTaskId`、`queueName` 返回 Java。
4. Worker 校验 RunSpec，加载指定数据集，使用 QWeSDK `TraderV2` 执行策略，发送带单调 `sequence` 的事件和标准结果。
5. Java 内部接口校验服务签名、runId、taskId、事件顺序、结果 checksum 和状态机，再持久化事件、日志、交易、持仓、摘要和运行环境。
6. 成功结果进入 `persisting -> succeeded` 并按实际用量结算积分；失败、超时或取消进入对应终态并按创建时快照幂等退款/释放。

Java 不直接运行 Python、不连接 Celery Broker、不访问 Docker Socket；Worker 不访问公网 Java API 或浏览器。

## 第一版策略入口

第一版冻结 QWeSDK 回调式策略接口：

```python
def initialize(context):
    pass

def handle_data(context, data):
    pass
```

Worker 通过适配器把该入口映射到 `TraderV2` 的日线生命周期和订单门面。`def strategy(context)`、任意 pandas 函数或缺少明确入口的代码不得被静默当作回测成功；未实现适配器时必须返回可诊断的策略协议错误。

## 失败和降级

- Gateway 不可用：Outbox 保留并退避重试，超过上限后标记发布失败并退款，不产生伪成功。
- Worker 拒绝 RunSpec、数据集不可用或策略协议错误：回传 `failed` 和稳定错误码。
- Worker 超时、取消或进程崩溃：Java 分别记录 `timed_out`、`cancelled` 或 `failed`，积分处理必须幂等。
- 结果校验、对象上传或数据库持久化失败：Run 不得进入 `succeeded`，进入可重试的持久化失败路径并保留审计信息。

## 验收门槛

必须使用真实 Java 进程、真实本地 Gateway、Redis/Celery、固定版本 QWeSDK Docker Worker、真实策略和 fixture 数据集完成：提交、排队、运行、事件、结果、积分结算、取消、失败和重试；随后重启前后端并使用 Chromium 模拟点击验证刷新、日志、结果和错误状态。

## 备选方案

- Java 直接发布 Celery 消息：安全和协议耦合风险高，不采用。
- 浏览器直接调用 Worker：无用户授权和任务审计边界，不采用。
