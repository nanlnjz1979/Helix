# R6-03 授权质量只读检查实施计划

1. 先为 Web 页面编写成功、无问题、403 和可重试错误测试并验证失败。
2. 增加 `adminClient.getEntitlementQuality`、管理员路由、导航和页面组件。
3. 增加 OpenAPI path 与响应 schemas，保持字段名和权限名一致。
4. 运行 Java 定向/全量测试、前端定向/全量测试、构建、OpenAPI 解析和 diff 检查。
5. 启动 Java 与 Web 后执行真实浏览器点击；若环境拒绝本机端口绑定，记录错误并不得以测试替代浏览器结果。
