# Helix 回测结果 JSON Schema

状态：草稿（结果契约 v1）  
Schema 文件：[backtest-result-v1.schema.json](api/schemas/backtest-result-v1.schema.json)

## 1. 使用范围

`GET /api/v1/backtests/{runId}/result` 只返回首屏摘要、曲线、告警、请求快照、产物引用和运行环境。交易、持仓和完整日志使用分页/下载接口。Worker 原始 QWeSDK 字段必须在内部适配层转换，前端不得读取 analyzer 私有字段。

任务未完成时结果接口返回 HTTP 202 和状态；校验成功后返回 HTTP 200。核心字段无法生成时返回 `RESULT_VALIDATION_FAILED`，不能返回空成功。

## 2. 口径

时间使用 ISO-8601，交易日使用 `YYYY-MM-DD`，默认 `Asia/Shanghai`。金额、数量和费用由 Java 使用 `BigDecimal` 计算，JSON 序列化为 number 或约定的 decimal 字符串；同一版本不能混用两种编码。收益、波动率和回撤是小数比率，回撤范围为 `[-1, 0]`。不可计算指标使用 JSON `null`，前端显示 `--`。

曲线必须按时间升序，净值起点为 1；交易接口按 `executedAt desc, tradeId desc` 稳定分页。`summary`、`series`、`warnings`、`runtime` 和 `artifacts` 是 v1 的稳定顶层字段。

## 3. 校验规则

1. `runId`、策略版本、数据集、taskId 与已冻结 RunSpec 一致。
2. 所有数值必须为有限值；日期不能超出请求区间；曲线无重复日期。
3. `endValue - startValue` 与 `totalPnl` 在定义的舍入误差内一致。
4. `maxDrawdown` 在 `[-1,0]`；关键指标、起止资产和交易数缺失则失败。
5. artifact 的 key、长度、SHA-256 和授权状态一致后才可用。
6. warning、risk event 和验证状态必须保留，不得因页面展示简化而丢失。

## 4. 版本策略

新增可选字段保持 v1 兼容；改变单位、字段含义、必填性、排序或删除字段必须发布 v2。Schema、示例、TypeScript Client、Java DTO、前端 fixture 和黄金用例必须同一提交更新。迁移来的旧结果统一标记 `legacy_unverified`。

