# 管理员创建策略分类 Katalon 自动化设计

## 目标

为 Helix 管理后台建立一条 Katalon Studio Web UI 端到端自动化：管理员登录后打开“策略分类”，创建一个唯一的顶级公开策略分类，并验证创建成功及刷新后的持久化结果。

## 范围

- 登录页填写管理员账号和密码并提交。
- 导航到 `/admin/categories`，验证“策略分类”页面和创建入口可用。
- 打开“创建分类”对话框，填写分类名称、描述、标签和公开可见性。
- 提交后验证 `POST /api/v1/admin/strategy-categories` 返回 `201`，页面显示“分类已创建”，列表出现新分类。
- 刷新页面，验证新分类仍在列表中。

不覆盖分类编辑、删除、层级循环、权限拒绝、策略归类和人员类别策略发布；这些是后续独立用例，避免一个用例承担多个业务条件。

## 测试数据与安全

- `HELIX_BASE_URL`：可访问的 Helix 前端地址，默认 `http://127.0.0.1:3002`。
- `HELIX_ADMIN_EMAIL`、`HELIX_ADMIN_PASSWORD`：专用管理员测试账号，通过 Katalon GlobalVariable/Profile 或环境变量注入，禁止写入脚本、仓库和报告日志。
- 分类名称由 `KATALON_CATEGORY_PREFIX`（默认 `Katalon自动化分类`）加时间戳组成，保证同级唯一。
- 分类默认创建为顶级、公开、无父分类；测试结果保留，便于刷新和人工复核。清理由单独的管理员维护任务负责，不在本用例中自动删除。

## Katalon 工程结构

目标工程目录为 `/Users/nan/git/Helix/katalon/`：

```text
Test Cases/Admin/TC-Admin-Create-Strategy-Category.tc
Scripts/Admin/TC-Admin-Create-Strategy-Category/Script*.groovy
Object Repository/Admin Login Page/*.rs
Object Repository/Admin Categories Page/*.rs
Test Suites/Admin/TS-Admin-Strategy-Category.ts
Profiles/default.glbl
```

脚本只通过 `findTestObject` 引用对象库，不在 Groovy 中写原始 XPath/CSS。用户名、密码和 URL 使用测试变量/GlobalVariable，密码字段使用 `setEncryptedText` 仅当 Profile 中存储的是 Katalon 加密值时启用。

## 断言与失败语义

- 登录后 URL 或页面标题表明已进入受保护页面；若权限不足，测试失败并记录实际提示。
- 创建请求必须返回 HTTP `201`；`403` 表示账号缺少 `ADMIN_STRATEGY_CATEGORY_MANAGE`，`409` 表示测试数据冲突，`422` 表示入参校验失败，均作为产品或环境问题保留证据。
- 页面必须显示“分类已创建”，并显示本次生成的分类名称。
- 刷新后列表仍出现该名称，证明写入已持久化，而非只验证前端本地状态。

## 执行边界

本地 Katalon Studio IDE 可直接运行该工程。命令行执行需要单独授权的 Katalon Runtime Engine；若未提供 KRE 和 API key，本次只做文件结构、XML、对象引用和脚本静态验证，不把未执行状态报告为通过。

