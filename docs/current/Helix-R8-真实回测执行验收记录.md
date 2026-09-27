# Helix R8 真实回测执行验收记录

## 验收范围

验证 Java API、Outbox、Execution Gateway、Redis/Celery、QWeSDK Worker、数据集目录、回调、结果持久化和积分结算组成的真实回测链路。

## 运行环境

- Java 21 Spring Boot API：`8082`
- Execution Gateway：`8090`
- PostgreSQL：`5432`
- Redis：`6379`
- Worker：`qwesdk:1.0.5`，队列 `backtest`
- 数据集来源：ClickHouse；Worker 通过部署环境注入的只读连接访问 Manifest 指定表，不挂载本地 CSV/Parquet 目录
- Gateway 与 Java 使用同一个本地联调 HMAC 密钥。生产环境必须改为密钥管理器注入值。

## 验收结果

测试 Run：`bt_54c844c35c0645d58b3bd23351bff38b`

- 创建接口返回 HTTP `202`。
- Worker 收到 `tasks.run_backtest`，并消费 `backtest` 队列。
- Java 收到 `started`、`queued`、`running`、`progress`、`persisting`、`succeeded` 回调事件。
- Run 状态为 `SUCCEEDED`，进度为 `100`。
- `backtest_results` 已写入标准摘要、曲线和运行时信息。
- `points_settlements` 为 `SETTLED`，报价 1 积分，实际扣除 1 积分。

## 修复记录

1. Gateway 镜像误安装根目录完整依赖，导致拉取 GUI 依赖过慢；改为只安装 `gateway/requirements.txt`。
2. Gateway SQLite 数据卷初始属主不正确；增加一次性初始化服务后，Gateway 保持非 root 运行。
3. Worker 镜像未包含新增的 `backtest_runner.py` 和 `data_catalog.py`；补入镜像并发布 `qwesdk:1.0.5`。
4. 回测子进程 `RLIMIT_AS=512 MiB` 无法映射 TA-Lib 原生库；Java 与 Worker 默认内存限制统一调整为 1 GiB。

## 验证命令

```bash
cd /Users/nan/git/QWeSDK
./.venv/bin/pytest -q docker/test_runtime_contract.py docker/app/test_worker_security.py
docker compose --env-file docker/qwesdk-runtime.env -f docker/docker-compose.runtime.yml ps
curl -fsS http://127.0.0.1:8090/health
docker exec qwesdk-worker celery -A celery_app inspect registered
docker exec qwesdk-worker celery -A celery_app inspect active_queues
```

Java 后端编译验证：

```bash
cd /Users/nan/git/Helix
./scripts/helix-java21.sh mvn -f backend -DskipTests compile
```

## 限制

本记录验证的是本机真实执行链路和 API 层回调。生产部署仍需替换本地密钥、配置真实数据集存储、固定镜像摘要，并执行真实浏览器端点击验收。
