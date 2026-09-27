# R5-04 回测报告设计

## 目标

对成功且已经持久化结果的回测提供可重复生成的 HTML 报告预览。报告必须按 Run 归属和 `BACKTEST_READ` 权限保护，生成失败不能改变回测终态。

## 方案

- PostgreSQL 新增 `V018__backtest_reports.sql`，保存 `report_id`、`run_id`、`owner_id`、格式、状态、HTML、SHA-256 和生成时间；`run_id` 唯一保证同一 Run 只有一个报告。
- `BacktestReportService` 先校验 Run 归属，再读取已持久化 `BacktestResult`。只有 Run 与结果均为 `succeeded` 才生成 HTML；已存在 READY 报告直接返回，重复请求不重新生成。
- HTML 仅由服务端转义后的摘要值生成，不执行用户代码、不读取 QWeSDK 私有字段、不返回永久对象存储地址或 `ownerId`。后续接对象存储时保持 DTO 和授权边界不变。
- `POST /api/v1/backtests/{runId}/report` 幂等生成，`GET` 查询报告；无报告返回 202，越权统一 403/404，结果未就绪返回 400。
- Web 结果页在成功状态显示“生成报告”，成功后以 sandbox iframe 预览 HTML，失败显示可重试错误。

## 验收与风险

覆盖成功生成、重复生成、非成功结果、未就绪、归属检查、权限拒绝、客户端请求封装和浏览器点击。当前版本将 HTML 内容放在数据库用于本地闭环，生产上线前必须切换到对象存储并增加 artifact 授权、大小限制、孤儿清理和异步 PDF 转换。
