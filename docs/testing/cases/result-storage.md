# 结果、产物、报告和比较用例

| 编号 | 优先级 | 场景 | 自动化层级 | 通过条件 |
|---|---|---|---|---|
| RESULT-001 | P0 | 合法结果回调 | Contract/DB | Schema、单位、时间和 checksum 全部通过 |
| RESULT-002 | P0 | 缺少核心指标 | Contract/DB | 结果拒绝，Run 不成功 |
| RESULT-003 | P0 | 不可计算指标 | API/E2E | API 为 null，前端显示 `--` |
| RESULT-004 | P0 | Artifact checksum/长度错误 | Storage/DB | 不可用、不进入成功态、触发清理 |
| RESULT-005 | P1 | 大结果上传后数据库失败 | Storage/DB/Chaos | 不产生可下载未登记对象 |
| RESULT-006 | P1 | 报告生成失败 | API/Worker | 回测仍可成功，报告可独立重试 |
| RESULT-007 | P0 | 交易/持仓分页权限 | API/DB/E2E | 排序稳定、总数正确、无越权 |
| RESULT-008 | P1 | 两个结果比较 | API/E2E | 不可比时阻断或告警，不强行判胜 |
| RESULT-009 | P0 | 历史迁移结果 | API/DB | 标记 legacy_unverified，不冒充可复现 |
| ART-001 | P1 | 过期/撤销下载地址 | API/Storage | 授权失效，不能访问永久地址 |
