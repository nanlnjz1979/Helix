# Helix Java API

R0 基础服务。当前只提供健康检查和 PostgreSQL/Flyway 基线，不接入真实用户回测任务。

## 环境变量

```text
HELIX_DB_URL=jdbc:postgresql://localhost:5432/helix
HELIX_DB_USERNAME=helix
HELIX_DB_PASSWORD=请通过本地密钥注入
HELIX_API_PORT=8080
```

## 启动

需要 Java 21 和 Maven。先启动隔离的 PostgreSQL，再执行：

```bash
mvn test
mvn spring-boot:run
```

健康检查：

```bash
curl http://localhost:8080/health/live
curl http://localhost:8080/health/ready
```

`/health/live` 只表示进程存活；`/health/ready` 会执行 `SELECT 1`，数据库不可用时返回 HTTP 503。Flyway 只向前迁移，业务数据导入不放在 Flyway 文件中。

## 前端联调

CRA 开发服务器通过 `frontend/src/setupProxy.js` 代理请求：

- `/health/*` 和 `/api/v1/*` -> `${HELIX_JAVA_API_TARGET:-http://localhost:8080}`
- 旧 `/api/*` -> `${HELIX_LEGACY_API_TARGET:-http://localhost:5001}`

启动前端时可覆盖 Java API 地址：

```bash
HELIX_JAVA_API_TARGET=http://localhost:8080 npm start
```

健康检查客户端使用 `/health/*`，业务客户端使用版本化的 `/api/v1/*`，两者不能混用。
