# 真实回测闭环 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让一次失败的 Worker 结果在 Helix 回测详情里显示稳定 `errorCode`，并让 ClickHouse 日线读取可以用本地假服务和一次真实账号验收。

**Architecture:** `errorCode` 不进入现有结果 checksum。Gateway 继续按今天的摘要字段计算 `payloadSha256`，Helix 把 `errorCode` 存进 `backtest_runs.error_code` 并随 `GET /api/v1/backtests/{runId}` 返回。结果回调最多重试 3 次；事件回调仍保持失败后跳过。ClickHouse 查询契约用进程内 HTTP 假服务锁定，真实库用单独命令验收，不进默认测试。

**Tech Stack:** Spring Boot 3.3 / Java 21 / Flyway / JUnit 5，Python 3.10+ / pytest，现有 Gateway SQLite 与 `ClickHouseDatasetLoader`。

## Global Constraints

- 不改 `payloadSha256` 的字段集合：`resultId`、`runId`、`celeryTaskId`、`schemaVersion`、`status`、`generatedAt`、`summary`、`series`、`warnings`、`artifacts`、`runtime`。
- `errorCode` 只允许大写字母、数字和下划线，最长 80。空值在失败结果里写成 `RESULT_FAILED`。
- 不把 stdout、stderr、Python traceback、策略源码或 ClickHouse 凭据写入 Helix 用户可见字段。
- 默认 `pytest` / `mvn test` 不连接真实 ClickHouse。真实验收必须显式设置 `QWESDK_REAL_CLICKHOUSE=1`。
- 数据集仍只使用 ClickHouse。不恢复 CSV/Parquet 生产读取。
- 不回退已经完成的 symbols RunSpec 和 Worker `STRATEGY_EXECUTION_FAILED` 信封。
- 保留当前未提交改动，不重置无关文件。

## 范围

本文件只实施下面的 Task 1 到 Task 4。后面五段是独立计划，完成本文件后再分别编写，不能提前改那些行为。

| 顺序 | 计划 | 完成标准 |
|---|---|---|
| 本文件 | 失败原因可见，ClickHouse 读取可验收 | 详情页拿到 `errorCode`；假服务测试锁定查询；真实命令读到日线 |
| 下一份 | 登记时探测 ClickHouse，质量状态由探测决定 | 缺表、缺列、空覆盖或三张复权表不齐时不能登记为 `ready` |
| 再下一份 | 单次回测选择 `none` / `qfq` / `hfq` | RunSpec 的 `dataset.adjustmentMode` 来自本次选择，并只查对应表 |
| 再下一份 | 运行中事件流 | Worker 事件在任务结束前到达 Gateway 和 Helix，进度不再等 `task.get()` |
| 再下一份 | 策略访问边界 | 策略子进程没有 ClickHouse 环境变量，也不能调用带任意 `table_name` 的旧取数接口 |
| 最后 | 取消、超时、结算、产物 | 真实多容器里取消和超时改变状态，积分与产物下载有对账记录 |

---

### Task 1: 把失败 errorCode 存进回测运行记录

**Files:**
- Create: `backend/src/main/resources/db/migration/V049__backtest_run_error_code.sql`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestResult.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunSnapshot.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunResponse.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestRunRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestResultService.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestResultServiceTest.java`

**Interfaces:**
- Consumes: Gateway 结果 JSON 里的可选 `errorCode`。checksum 计算继续忽略它。
- Produces: `BacktestResult.errorCode()`、`BacktestRunSnapshot.errorCode()`、`BacktestRunResponse.errorCode()`。失败回调后 `GET` 响应含同一个代码。

- [ ] **Step 1: Write the failing test**

`BacktestResultServiceTest` 使用 mock 的 `runs`，没有单独的 `runService`。在该类增加下面两个测试，失败结果沿用现有 `result(...)` 夹具，只把状态改成 `failed`：

```java
@Test
void failedResultRecordsStableErrorCodeAndKeepsChecksumFields() {
    when(runs.findById("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING)));
    when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);
    BacktestResult result = failedResult("STRATEGY_EXECUTION_FAILED");

    service.accept("bt_1", result);

    verify(runs).recordErrorCode("bt_1", "STRATEGY_EXECUTION_FAILED");
    assertThat(BacktestResultChecksum.sha256(mapper, result))
            .isEqualTo(result.payloadSha256());
}

@Test
void failedResultWithoutErrorCodeRecordsResultFailed() {
    when(runs.findById("bt_1")).thenReturn(Optional.of(snapshot(BacktestRunStatus.RUNNING)));
    when(results.insertIfAbsent(any(BacktestResult.class))).thenReturn(true);

    service.accept("bt_1", failedResult(null));

    verify(runs).recordErrorCode("bt_1", "RESULT_FAILED");
}
```

`failedResult(String errorCode)` 调用现有结果构造器，`status` 为 `failed`，`summary` 与 `series` 使用 `Map.of()`。checksum 仍按 `BacktestResultChecksum.sha256(mapper, result)` 生成，不把 `errorCode` 放进摘要。

`BacktestResult`、`BacktestRunSnapshot`、`BacktestRunResponse` 增加末尾组件后，现有 `new` 调用会无法编译。每个紧凑构造器末尾传 `null`，不要改已有成功路径断言。

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -f backend/pom.xml -Dtest=BacktestResultServiceTest test`

Expected: 编译失败或断言失败，因为运行记录还没有 `errorCode`。

- [ ] **Step 3: Write the minimal implementation**

`V049__backtest_run_error_code.sql`：

```sql
ALTER TABLE backtest_runs ADD COLUMN IF NOT EXISTS error_code VARCHAR(80);
```

`BacktestResult`、`BacktestRunSnapshot`、`BacktestRunResponse` 的规范组件末尾增加 `String errorCode`。所有已有紧凑构造器把该参数传为 `null`。`BacktestResultChecksum.sha256` 的 canonical map 不加入 `errorCode`。

`JdbcBacktestRunRepository` 的四条 SELECT 增加 `error_code`，`mapOne` 读入快照。新增：

```java
@Override
public void recordErrorCode(String runId, String errorCode) {
    jdbc.update("UPDATE backtest_runs SET error_code = ? WHERE run_id = ?", errorCode, runId);
}
```

`BacktestResultService.accept` 在失败分支、状态更新之前调用：

```java
String errorCode = result.errorCode();
if (errorCode == null || !errorCode.matches("[A-Z0-9_]{1,80}")) {
    errorCode = "RESULT_FAILED";
}
runs.recordErrorCode(runId, errorCode);
```

成功结果不写 `error_code`。

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -f backend/pom.xml -Dtest=BacktestResultServiceTest test`

Expected: `BacktestResultServiceTest` 全部通过。

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/resources/db/migration/V049__backtest_run_error_code.sql \
  backend/src/main/java/com/helix/quant/backtest/BacktestResult.java \
  backend/src/main/java/com/helix/quant/backtest/BacktestRunSnapshot.java \
  backend/src/main/java/com/helix/quant/backtest/BacktestRunResponse.java \
  backend/src/main/java/com/helix/quant/backtest/BacktestRunRepository.java \
  backend/src/main/java/com/helix/quant/backtest/JdbcBacktestRunRepository.java \
  backend/src/main/java/com/helix/quant/backtest/BacktestResultService.java \
  backend/src/test/java/com/helix/quant/backtest/BacktestResultServiceTest.java
git commit -m "fix: persist backtest failure error codes"
```

---

### Task 2: 结果回调失败后重试三次

**Files:**
- Modify: `QWeSDK/gateway/gateway_service.py`
- Test: `QWeSDK/gateway/tests/test_gateway_service.py`

**Interfaces:**
- Consumes: Task 1 已能接收带 `errorCode` 的结果。本任务不改变结果 JSON 字段。
- Produces: `_post_result_callback(path, payload)` 对结果回调最多 POST 3 次。事件回调仍是一次失败即 `continue`。三次都失败时，Gateway SQLite 仍保存 Worker 结果和 `errorCode`。

- [ ] **Step 1: Write the failing test**

```python
def test_result_callback_retries_then_keeps_stored_error_code(service, monkeypatch):
    body, headers = request(service, spec())
    service.submit("bt_1", body, headers)
    attempts = {"count": 0}

    def flaky(path, payload):
        attempts["count"] += 1
        if attempts["count"] < 3:
            raise TimeoutError("temporary")

    class FailedTask:
        def get(self, timeout):
            return {
                "schemaVersion": "1.0",
                "runId": "bt_1",
                "status": "failed",
                "errorCode": "STRATEGY_EXECUTION_FAILED",
                "summary": {},
                "series": {},
                "runtime": {},
                "events": [],
            }

    monkeypatch.setattr(service, "_post_callback", flaky)
    monkeypatch.setattr(service, "_pause_before_callback_retry", lambda _attempt: None)
    service._bridge_result(spec(), "celery-test-1", FailedTask())

    assert attempts["count"] == 3
    assert service.store.get_result("bt_1")["errorCode"] == "STRATEGY_EXECUTION_FAILED"
```

`request`、`spec` 和 `service` 使用 `test_gateway_service.py` 已有夹具。事件回调不经过这个重试函数。

- [ ] **Step 2: Run the test to verify it fails**

Run: `pytest -q gateway/tests/test_gateway_service.py::test_result_callback_retries_then_keeps_stored_error_code`

Expected: 回调只发生一次，或异常逃出 `_bridge_result` 后存储里没有结果。

- [ ] **Step 3: Write the minimal implementation**

在 `GatewayService` 增加可替换的等待函数，测试里把它替换成空操作：

```python
def _pause_before_callback_retry(self, attempt: int) -> None:
    time.sleep(min(2 ** (attempt - 1), 4))
```

结果回调单独走：

```python
def _post_result_callback(self, path: str, payload: dict[str, Any]) -> None:
    last_error = None
    for attempt in range(1, 4):
        try:
            self._post_callback(path, payload)
            return
        except Exception as error:
            last_error = error
            if attempt < 3:
                self._pause_before_callback_retry(attempt)
    raise last_error
```

`_bridge_result` 里事件循环继续调用 `_post_callback`。结果投递改为 `_post_result_callback`。三次失败后的外层 `except` 仍返回，但必须发生在 `store.save_result` 之后。

- [ ] **Step 4: Run the test to verify it passes**

Run: `pytest -q gateway/tests/test_gateway_service.py`

Expected: 该文件全部通过。

- [ ] **Step 5: Commit**

```bash
git add gateway/gateway_service.py gateway/tests/test_gateway_service.py
git commit -m "fix: retry gateway result callbacks"
```

这条提交在 QWeSDK 仓库，不和 Helix 的 Task 1 混在同一次提交。

---

### Task 3: 用假 ClickHouse 锁定日线查询

**Files:**
- Modify: `QWeSDK/tests/worker/test_data_access.py`，文件不存在时创建该路径
- Modify: `QWeSDK/m/data_access/clickhouse.py`，仅当测试证明查询参数或列投影偏离协议时

**Interfaces:**
- Consumes: `ClickHouseDatasetLoader.load_daily(manifest, symbols, start_date, end_date, adjustment_mode)`。
- Produces: 查询使用 `default` 库、复权模式对应表、参数化 `code` 与日期，以及固定列 `code,date,open,high,low,close,volume`。

- [ ] **Step 1: Write the failing test**

启动 `http.server.ThreadingHTTPServer`，记录最后一次 POST 的 URL query 和 body。响应两行 `JSONEachRow`。测试调用：

```python
def test_load_daily_posts_parameterized_protocol_query():
    manifest = valid_manifest(tables={"none": "daily_none", "qfq": "daily_qfq", "hfq": "daily_hfq"})
    frames = loader.load_daily(
        manifest, ["600000.SH", "000001.SZ"], "2024-01-02", "2024-01-05", "qfq"
    )
    assert request_query["param_codes"] == '["000001.SZ","600000.SH"]'
    assert "daily_qfq" in request_body
    assert "daily_none" not in request_body
    assert set(frames) == {"000001.SZ", "600000.SH"}
```

`valid_manifest` 复用现有 Manifest 夹具。响应行必须包含协议列，日期可解析。

- [ ] **Step 2: Run the test to verify it fails**

Run: `pytest -q tests/worker/test_data_access.py::test_load_daily_posts_parameterized_protocol_query`

Expected: 连接失败、查询文本不包含 `daily_qfq`，或返回帧为空。若当前实现对假服务已经满足断言，保留测试并继续 Step 4，不另改生产代码。

- [ ] **Step 3: Write the minimal implementation**

只修正测试暴露的偏差。协议列保持 `REQUIRED_COLUMNS`。标的继续用 `param_codes`，日期继续用 `param_start_date` 与 `param_end_date`。表名只来自 `components.daily.tables[adjustment_mode]`。

- [ ] **Step 4: Run the test to verify it passes**

Run: `pytest -q tests/worker/test_data_access.py`

Expected: 数据访问测试通过。

- [ ] **Step 5: Commit**

```bash
git add tests/worker/test_data_access.py m/data_access/clickhouse.py
git commit -m "test: lock clickhouse daily query contract"
```

---

### Task 4: 增加显式真实 ClickHouse 验收命令

**Files:**
- Create: `QWeSDK/scripts/real_clickhouse_daily_check.py`
- Test: `QWeSDK/tests/worker/test_real_clickhouse_check.py`

**Interfaces:**
- Consumes: `ClickHouseDatasetLoader` 与环境变量 `QWESDK_REAL_CLICKHOUSE`、`QWESDK_CLICKHOUSE_URL`、`QWESDK_CLICKHOUSE_USER`、`QWESDK_CLICKHOUSE_PASSWORD`、`QWESDK_CLICKHOUSE_TABLE_NONE`、`QWESDK_CLICKHOUSE_SYMBOLS`、`QWESDK_CLICKHOUSE_START`、`QWESDK_CLICKHOUSE_END`。
- Produces: 未设置 `QWESDK_REAL_CLICKHOUSE=1` 时命令退出码 2。设置后读取非空日线，缺协议列或空结果时退出码 1。

- [ ] **Step 1: Write the failing test**

```python
def test_real_check_refuses_to_run_without_opt_in(monkeypatch):
    monkeypatch.delenv("QWESDK_REAL_CLICKHOUSE", raising=False)
    assert real_clickhouse_daily_check.main([]) == 2
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `pytest -q tests/worker/test_real_clickhouse_check.py::test_real_check_refuses_to_run_without_opt_in`

Expected: 模块不存在。

- [ ] **Step 3: Write the minimal implementation**

`scripts/real_clickhouse_daily_check.py` 在 `QWESDK_REAL_CLICKHOUSE` 不是 `1` 时打印 `real ClickHouse check disabled` 并返回 2。启用时读取上述环境变量，构造 `storageMode=immutable_table`、`sourceType=clickhouse`、三张表都指向 `QWESDK_CLICKHOUSE_TABLE_NONE` 的 Manifest，调用 `load_daily(..., adjustment_mode="none")`。每个请求标的都要有行，且列包含 `REQUIRED_COLUMNS`。成功打印每个标的的行数并返回 0。

默认测试只覆盖退出码 2，不访问网络。

- [ ] **Step 4: Run the test to verify it passes**

Run: `pytest -q tests/worker/test_real_clickhouse_check.py`

Expected: 通过。

真实数据另跑，不作为本步骤的通过条件：

```bash
QWESDK_REAL_CLICKHOUSE=1 \
QWESDK_CLICKHOUSE_URL=http://127.0.0.1:8123 \
QWESDK_CLICKHOUSE_USER=default \
QWESDK_CLICKHOUSE_PASSWORD=... \
QWESDK_CLICKHOUSE_TABLE_NONE=daily_none \
QWESDK_CLICKHOUSE_SYMBOLS=000001.SZ,600000.SH \
QWESDK_CLICKHOUSE_START=2024-01-02 \
QWESDK_CLICKHOUSE_END=2024-01-31 \
python scripts/real_clickhouse_daily_check.py
```

Expected: 退出码 0，并打印两个标的的正行数。

- [ ] **Step 5: Commit**

```bash
git add scripts/real_clickhouse_daily_check.py tests/worker/test_real_clickhouse_check.py
git commit -m "test: add explicit real clickhouse daily check"
```

---

## 本文件完成后的检查

- `mvn -q -f backend/pom.xml -Dtest=BacktestResultServiceTest test`
- `pytest -q gateway/tests/test_gateway_service.py tests/worker/test_data_access.py tests/worker/test_real_clickhouse_check.py`
- 用真实环境变量运行 `scripts/real_clickhouse_daily_check.py`，保留退出码和行数输出。

这只证明失败代码可见、结果回调会重试、日线查询契约和真实表可读。它还不证明浏览器提交到 Helix、Celery、Worker 的整条运行已经闭环。
