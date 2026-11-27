# 模拟器与回测成交一致性根治实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让采用新版策略创建的新模拟会话，在固定参数、股票池、行情预热锚点、数据集来源与辅助窗口下，逐日产生与连续回测一致的信号、成交、持仓和收益，并把拒单与失败原因在页面上可见。

**Architecture:** 先在 QWeSDK/Helix 落地逐字节一致的 `contracts/simulator-day/v2` 契约，再以共享契约模块校验冻结输入与策略状态；QWeSDK 单日推进复用连续回测的冻结辅助数据、固定行情面板和前一交易日收盘估值；Helix 在会话创建时冻结来源回测输入，在推进时原样发出；新版海龟策略通过 `persist_get/persist_set` 显式维护跨日台账；前端展示拒单与不可修复旧会话的重建指引。

**Tech Stack:** Python 3.12 / pytest / pandas / jsonschema，Java 21 / Spring Boot / JUnit 5 / Mockito，React / Jest / Testing Library，JSON Schema 2020-12，PostgreSQL JSONB，Celery/Gateway 日推进链路，CUA 浏览器验收。

## Global Constraints

- 唯一设计来源：`docs/superpowers/specs/2026-11-13-simulator-backtest-parity-design.md` v2.1；实施的跨仓字段只使用 `contracts/simulator-day/v2` 契约已声明字段。
- `SimDaySpec` 顶层 `schemaVersion: "1.0"` 与现有必填字段不变；新增字段只能是可选 `priceWarmupStartDate`、`auxiliaryWarmupDays`、`frozenSymbols`，以及既有 `benchmark`。
- `portfolioState.strategyContext` 是平铺结构；`contextStateVersion: "2.0"`、`declaredStateKeys`、`requiredIndicatorDays`、冻结输入元信息和策略状态键都由契约声明，`persist_set()` 直接写平铺键。
- 日推进入口只接受 `"contextStateVersion": "2.0"`；缺失、未知非空版本、声明不齐全或旧会话 `strategyContext: {}` 返回 `STRATEGY_STATE_UNDECLARED`，不自动恢复。
- 股票池使用回测结果 `runtime.resolvedSymbols` 的有序冻结列表；日推进不得调用 `select_stocks()` 或 `resolve_run_symbols()`。
- 行情面板固定左端点 `priceWarmupStartDate`，右端点只到 `tradeDate`；辅助窗口独立按 `auxiliaryWarmupDays`（默认 500 自然日）及 `requiredIndicatorDays × 2` 取上界，终点也只到 `tradeDate`。
- `benchmark` 必须传入 QWeSDK 内部 `run_like`，`financialMetrics` 按回测既有规则跳过。
- 组合估值使用引擎实际 raw/execution 面板中 `tradeDate` 前一交易日 `close`；不能用目标日 `open`，不能用复权信号面板；无历史 bar 保留 `avgPrice` 并输出 `POSITION_MARK_FALLBACK`。
- 拒单 warnings 只使用 `engine.orders` 实有字段：`stock_code`、`amount`、`message`；不输出 `price`，不改 `TraderV2`；`message` 以 `[ORDER_REJECTED]` 开头。
- 不新增数据库表、列或 Flyway 迁移；不新增对外 `SimulatorSession` 字段；不修改 `help/ErrorCodes.js`。
- 存量会话不可修复；不写生产库、不创建生产会话、不提交生产推进、不部署，不自动 commit/push。
- Helix 工作分支 `feat/dataset-composite-bundle-20261104`；QWeSDK 已从 `main` 切到 `fix/simulator-backtest-parity-20261113`，保留两仓既有未提交改动。
- 用户已要求「继续实现」；执行方式选 **Inline Execution**（`executing-plans`），不派子代理。

---

## 文件结构与责任

- QWeSDK `contracts/simulator-day/v2/`：机器契约、样例、README；Helix `docs/current/api/schemas/simulator-day/v2/`：逐字节镜像。
- QWeSDK `m/worker/sim_day_contract.py`：唯一的 Python 侧契约校验/冻结输入/状态声明实现。
- QWeSDK `m/worker/sim_day_spec.py`：只做轻量 spec 归一化，兼容旧 Gateway 提交。
- QWeSDK `m/worker/sim_advance.py`：v2 fail-closed、固定预热、冻结股票池、辅助数据、状态/估值、拒单 warnings。
- QWeSDK `m/worker/backtest.py`：连续回测结果写 `runtime.resolvedSymbols`。
- QWeSDK `examples/turtle_trend_qwesdk_v7.py` 与 `examples/turtle_trend_qwesdk_v7.parameter_schema.json`：新版策略与能力声明。
- Helix `backend/src/main/java/com/helix/quant/simulator/SimulatorParityContract.java`：唯一 Java 侧契约构造/校验/指纹实现。
- Helix `SimulatorSessionService.java`：会话创建时冻结回测输入并初始化 v2 `strategyContext`。
- Helix `SimulatorAdvanceService.java`：逐日发出冻结字段，失败回调仍不落账。
- Helix `frontend/src/pages/SimulatorSessions.js`：拒单提示、旧会话重建指引、错误码文案。
- Helix `scripts/verify-simulator-day-contract.sh`：双仓 SHA-256 与样例校验。
- Helix `docs/current/api/openapi.yaml`、`docs/Helix-设计文档.html`：只改描述/索引，不改响应结构。
- QWeSDK `docs/superpowers/specs/2026-11-13-simulator-backtest-parity-summary.md`：双仓可追溯摘要。

---

### Task 1: 落地双仓 v2 契约与一致性脚本

**Files:**
- Create: `/Users/nan/git/QWeSDK/contracts/simulator-day/v2/sim-day-spec.schema.json`
- Create: `/Users/nan/git/QWeSDK/contracts/simulator-day/v2/sim-advance-result.schema.json`
- Create: `/Users/nan/git/QWeSDK/contracts/simulator-day/v2/examples/sim-day-success.json`
- Create: `/Users/nan/git/QWeSDK/contracts/simulator-day/v2/examples/sim-day-failure.json`
- Create: `/Users/nan/git/QWeSDK/contracts/simulator-day/v2/README.md`
- Create: `/Users/nan/git/Helix/docs/current/api/schemas/simulator-day/v2/` 下同名五文件（逐字节复制）
- Create: `/Users/nan/git/Helix/scripts/verify-simulator-day-contract.sh`
- Test: `/Users/nan/git/QWeSDK/tests/contract/test_simulator_day_v2.py`

**Interfaces:**
- Consumes: v2.1 spec §6.1、§6.6、§11。
- Produces: `sim-day-spec.schema.json` 的 `$defs.strategyContextV2`、`sim-advance-result.schema.json` 的 `$defs.warning`，供任务 2/15 校验；`verify-simulator-day-contract.sh` 供最终验证。

- [ ] **Step 1: 写失败测试**

```python
# tests/contract/test_simulator_day_v2.py
import json
from pathlib import Path
import pytest
from jsonschema import Draft202012Validator

ROOT = Path(__file__).resolve().parents[2]
CONTRACT = ROOT / "contracts" / "simulator-day" / "v2"
HELIX = ROOT.parent / "Helix" / "docs" / "current" / "api" / "schemas" / "simulator-day" / "v2"
NAMES = [
    "sim-day-spec.schema.json",
    "sim-advance-result.schema.json",
    "examples/sim-day-success.json",
    "examples/sim-day-failure.json",
    "README.md",
]


def test_contract_files_are_byte_identical_in_both_repositories():
    for name in NAMES:
        assert (CONTRACT / name).read_bytes() == (HELIX / name).read_bytes(), name


def test_schema_and_examples_validate():
    spec_schema = json.loads((CONTRACT / "sim-day-spec.schema.json").read_text())
    result_schema = json.loads((CONTRACT / "sim-advance-result.schema.json").read_text())
    Draft202012Validator.check_schema(spec_schema)
    Draft202012Validator.check_schema(result_schema)
    Draft202012Validator(spec_schema).validate(
        json.loads((CONTRACT / "examples/sim-day-success.json").read_text()))
    Draft202012Validator(result_schema).validate(
        json.loads((CONTRACT / "examples/sim-day-failure.json").read_text()))


def test_v2_context_requires_frozen_state_metadata():
    schema = json.loads((CONTRACT / "sim-day-spec.schema.json").read_text())
    spec = json.loads((CONTRACT / "examples/sim-day-success.json").read_text())
    spec["portfolioState"]["strategyContext"] = {}
    with pytest.raises(Exception):
        Draft202012Validator(schema).validate(spec)
```

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/contract/test_simulator_day_v2.py -q`
Expected: FAIL，契约目录不存在。

- [ ] **Step 3: 写契约文件**

`sim-day-spec.schema.json` 的关键定义（完整文件按此结构写盘，顶层 `additionalProperties: true`）：

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://helix.local/contracts/simulator-day/v2/sim-day-spec.schema.json",
  "title": "SimDaySpec schemaVersion 1.0 with v2 strategy state",
  "type": "object",
  "required": ["schemaVersion", "advanceId", "sessionId", "tradeDate", "strategyCode", "strategyEntryPoint", "dataset", "symbols", "portfolioState", "expectedPortfolioStateVersion"],
  "properties": {
    "schemaVersion": {"const": "1.0"},
    "advanceId": {"type": "string", "minLength": 1},
    "sessionId": {"type": "string", "minLength": 1},
    "tradeDate": {"type": "string", "format": "date"},
    "strategyCode": {"type": "string", "minLength": 1},
    "strategyEntryPoint": {"type": "string", "minLength": 1},
    "dataset": {"type": "object"},
    "symbols": {"type": "array", "items": {"type": "string"}},
    "frozenSymbols": {"type": "array", "minItems": 1, "uniqueItems": true, "items": {"type": "string", "minLength": 1}},
    "priceWarmupStartDate": {"type": "string", "format": "date"},
    "auxiliaryWarmupDays": {"type": "integer", "minimum": 1, "default": 500},
    "benchmark": {"type": ["string", "null"]},
    "executionAdjustmentMode": {"type": ["string", "null"]},
    "parameters": {"type": "object"},
    "expectedPortfolioStateVersion": {"type": "integer", "minimum": 0},
    "portfolioState": {"$ref": "#/$defs/portfolioStateV2"}
  },
  "$defs": {
    "declaration": {
      "type": "object",
      "required": ["key", "role", "positionsPath"],
      "properties": {
        "key": {"type": "string", "minLength": 1},
        "role": {"enum": ["positionLedger", "custom"]},
        "positionsPath": {"type": "string", "minLength": 1}
      },
      "additionalProperties": false
    },
    "strategyContextV2": {
      "type": "object",
      "required": ["contextStateVersion", "declaredStateKeys", "requiredIndicatorDays", "auxiliaryWarmupDays", "frozenParameters", "frozenSymbols", "priceWarmupStartDate", "benchmark", "executionAdjustmentMode", "datasetFingerprint", "auxiliaryFingerprint"],
      "properties": {
        "contextStateVersion": {"const": "2.0"},
        "declaredStateKeys": {"type": "array", "minItems": 1, "items": {"$ref": "#/$defs/declaration"}},
        "requiredIndicatorDays": {"type": "integer", "minimum": 1},
        "auxiliaryWarmupDays": {"type": "integer", "minimum": 1},
        "frozenParameters": {"type": "object"},
        "frozenSymbols": {"type": "array", "items": {"type": "string"}},
        "priceWarmupStartDate": {"type": "string", "format": "date"},
        "benchmark": {"type": ["string", "null"]},
        "executionAdjustmentMode": {"type": ["string", "null"]},
        "datasetFingerprint": {"type": "string", "minLength": 1},
        "auxiliaryFingerprint": {"type": "string"}
      },
      "additionalProperties": true
    },
    "portfolioStateV2": {
      "type": "object",
      "required": ["schemaVersion", "cash", "positions", "nextOrderId", "strategyContext", "meta"],
      "properties": {
        "schemaVersion": {"const": "1.0"},
        "cash": {"type": ["string", "number"]},
        "positions": {"type": "object"},
        "nextOrderId": {"type": "integer", "minimum": 1},
        "strategyContext": {"$ref": "#/$defs/strategyContextV2"},
        "meta": {"type": "object"}
      },
      "additionalProperties": true
    }
  },
  "additionalProperties": true
}
```

`sim-advance-result.schema.json` 的 `warnings` 与 `errorCode` 定义（完整文件写盘）：

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://helix.local/contracts/simulator-day/v2/sim-advance-result.schema.json",
  "title": "SimAdvanceResult schemaVersion 1.0",
  "type": "object",
  "required": ["schemaVersion", "advanceId", "sessionId", "tradeDate", "status", "expectedPortfolioStateVersion", "dayTrades", "portfolioState", "warnings"],
  "properties": {
    "schemaVersion": {"const": "1.0"},
    "status": {"enum": ["succeeded", "failed"]},
    "errorCode": {"enum": ["DATASET_NOT_READY", "SIM_DAY_ADVANCE_FAILED", "AUXILIARY_DATA_UNAVAILABLE", "SIM_INPUT_MISMATCH", "STRATEGY_STATE_UNDECLARED", "STRATEGY_STATE_MISMATCH"]},
    "errorMessage": {"type": "string"},
    "dayTrades": {"type": "array", "items": {"type": "object"}},
    "portfolioState": {"type": "object"},
    "positionSnapshots": {"type": "array", "items": {"type": "object"}},
    "warnings": {"type": "array", "items": {"$ref": "#/$defs/warning"}},
    "generatedAt": {"type": "string"},
    "expectedPortfolioStateVersion": {"type": "integer", "minimum": 0},
    "advanceId": {"type": "string"},
    "sessionId": {"type": "string"},
    "tradeDate": {"type": "string", "format": "date"}
  },
  "$defs": {
    "warning": {
      "type": "object",
      "required": ["code", "message"],
      "properties": {
        "code": {"enum": ["ORDER_REJECTED", "POSITION_MARK_FALLBACK", "DATASET_NOT_READY", "AUXILIARY_DATA_UNAVAILABLE", "SIM_INPUT_MISMATCH", "STRATEGY_STATE_UNDECLARED", "STRATEGY_STATE_MISMATCH"]},
        "message": {"type": "string", "minLength": 1},
        "symbol": {"type": "string"},
        "side": {"enum": ["buy", "sell"]},
        "quantity": {"type": "number"}
      },
      "additionalProperties": false
    }
  },
  "additionalProperties": true
}
```

`examples/sim-day-success.json` 写完整 v2 spec：`tradeDate=2024-01-02`、`symbols/frozenSymbols=["AAA"]`、`priceWarmupStartDate=2023-12-01`、`auxiliaryWarmupDays=500`、`benchmark="000300.SH"`、`parameters={"beforeStartDays":32,"entryWindow":20}`、`portfolioState.strategyContext` 包含全部保留键和 `turtle_state={"positions":{}}`。`examples/sim-day-failure.json` 写 `status=failed`、`errorCode=STRATEGY_STATE_UNDECLARED`、`portfolioState.strategyContext={}`、`warnings=[]`。README 写明 `contextStateVersion=2.0`、旧平铺 `strategyContext` 仅由 `parse_portfolio_state()` 兼容读取、日推进 fail-closed、指纹格式 `id@frozenSourceVersion@frozenManifestHash` 与 `role@id@version@manifestHash` 按角色排序后 `|` 连接、破坏性变更升 v3。

`scripts/verify-simulator-day-contract.sh` 用 `shasum -a 256` 兼容 macOS，比较上述五个文件的字节；用 `python3 -c 'import jsonschema...'` 校验 schema 与两个样例，缺少 `jsonschema` 时只打印 `SKIP` 并校验哈希。脚本开头 `set -euo pipefail`，路径由 `HELIX_ROOT` 与 `QWESDK_ROOT=${QWESDK_ROOT:-$(cd "$HELIX_ROOT/../QWeSDK" && pwd)}` 推导。

- [ ] **Step 4: 复制镜像并运行测试**

Run:

```bash
mkdir -p /Users/nan/git/Helix/docs/current/api/schemas/simulator-day/v2/examples
cp /Users/nan/git/QWeSDK/contracts/simulator-day/v2/*.json /Users/nan/git/QWeSDK/contracts/simulator-day/v2/README.md /Users/nan/git/Helix/docs/current/api/schemas/simulator-day/v2/
cp /Users/nan/git/QWeSDK/contracts/simulator-day/v2/examples/*.json /Users/nan/git/Helix/docs/current/api/schemas/simulator-day/v2/examples/
chmod +x /Users/nan/git/Helix/scripts/verify-simulator-day-contract.sh
cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/contract/test_simulator_day_v2.py -q
/Users/nan/git/Helix/scripts/verify-simulator-day-contract.sh
```

Expected: 3 tests PASS；脚本输出 `PASS: simulator-day/v2 契约一致且样例校验通过`。

---

### Task 2: Python 契约模块与 v2 测试夹具

**Files:**
- Create: `/Users/nan/git/QWeSDK/m/worker/sim_day_contract.py`
- Create: `/Users/nan/git/QWeSDK/tests/worker/test_sim_day_contract.py`
- Create: `/Users/nan/git/QWeSDK/tests/worker/sim_day_v2_fixture.py`

**Interfaces:**
- Consumes: Task 1 的字段名与指纹格式。
- Produces: `SimDayContractError(code, message)`、`initial_strategy_context(...)`、`validated_contract_context(...)`、`validate_frozen_inputs(...)`、`position_ledger_keys(...)`、`effective_auxiliary_days(...)`、`dataset_fingerprint(...)`、`auxiliary_fingerprint(...)`；测试夹具 `v2_initial_state(...)`、`v2_spec(...)`、`v2_frames(...)`。

- [ ] **Step 1: 写失败测试**

```python
# tests/worker/test_sim_day_contract.py
import pytest
from m.worker.sim_day_contract import (
    SimDayContractError, dataset_fingerprint, auxiliary_fingerprint,
    initial_strategy_context, validated_contract_context,
    validate_frozen_inputs, position_ledger_keys, effective_auxiliary_days,
)

DECL = [{"key": "turtle_state", "role": "positionLedger", "positionsPath": "positions"}]


def test_initial_context_has_flat_ledger_and_frozen_inputs():
    inputs = {"frozenParameters": {"beforeStartDays": 300}, "frozenSymbols": ["AAA"],
              "priceWarmupStartDate": "2023-03-07", "benchmark": "000300.SH",
              "executionAdjustmentMode": "none", "datasetFingerprint": "d@v@h",
              "auxiliaryFingerprint": "marketIndexDaily@a@v@h"}
    context = initial_strategy_context(declarations=DECL, required_indicator_days=200,
                                       auxiliary_warmup_days=500, frozen_inputs=inputs)
    assert context["contextStateVersion"] == "2.0"
    assert context["turtle_state"] == {"positions": {}}
    assert validated_contract_context(context) == DECL


def test_missing_version_and_missing_declared_key_fail_closed():
    inputs = {"frozenParameters": {}, "frozenSymbols": ["AAA"], "priceWarmupStartDate": "2023-03-07",
              "benchmark": "", "executionAdjustmentMode": "", "datasetFingerprint": "d@v@h",
              "auxiliaryFingerprint": ""}
    context = initial_strategy_context(DECL, 200, 500, inputs)
    del context["contextStateVersion"]
    with pytest.raises(SimDayContractError) as exc:
        validated_contract_context(context)
    assert exc.value.code == "STRATEGY_STATE_UNDECLARED"
    context = initial_strategy_context(DECL, 200, 500, inputs)
    del context["turtle_state"]
    with pytest.raises(SimDayContractError) as exc:
        validated_contract_context(context)
    assert exc.value.code == "STRATEGY_STATE_UNDECLARED"


def test_frozen_inputs_and_ledger_mismatch_fail_closed():
    inputs = {"frozenParameters": {"beforeStartDays": 300}, "frozenSymbols": ["AAA"],
              "priceWarmupStartDate": "2023-03-07", "benchmark": "000300.SH",
              "executionAdjustmentMode": "none", "datasetFingerprint": "d@v@h",
              "auxiliaryFingerprint": ""}
    context = initial_strategy_context(DECL, 200, 500, inputs)
    spec = {"parameters": {"beforeStartDays": 300}, "symbols": ["AAA"], "frozenSymbols": ["AAA"],
            "priceWarmupStartDate": "2023-03-07", "benchmark": "000300.SH",
            "executionAdjustmentMode": "none",
            "dataset": {"id": "d", "frozenSourceVersion": "v", "frozenManifestHash": "h"}}
    validate_frozen_inputs(spec, context)
    spec["frozenSymbols"] = ["AAA", "BBB"]
    with pytest.raises(SimDayContractError) as exc:
        validate_frozen_inputs(spec, context)
    assert exc.value.code == "SIM_INPUT_MISMATCH"
    with pytest.raises(SimDayContractError) as exc:
        position_ledger_keys(context, DECL[0], {"AAA": 100})
    assert exc.value.code == "STRATEGY_STATE_MISMATCH"
    assert effective_auxiliary_days(context, {"auxiliaryWarmupDays": 500}) == 500


def test_fingerprints_are_stable_and_sorted():
    dataset = {"id": "d", "frozenSourceVersion": "v", "frozenManifestHash": "h",
               "auxiliaryComponents": [
                 {"role": "marketIndexDaily", "id": "m", "version": "2", "manifestHash": "mh2"},
                 {"role": "indexConstituents", "id": "i", "version": "1", "manifestHash": "mh1"}]}
    assert dataset_fingerprint(dataset) == "d@v@h"
    assert auxiliary_fingerprint(dataset) == (
        "indexConstituents@i@1@mh1|marketIndexDaily@m@2@mh2")
```

`tests/worker/sim_day_v2_fixture.py` 提供 `v2_initial_state(capital=100000, positions=None, declarations=DECL, parameters=None, trade_date="2024-01-02", auxiliary_components=None, benchmark="000300.SH", context_overrides=None)` 和 `v2_spec(code, trade_date, portfolio_state, version=0, overrides=None)`；`v2_spec` 从 `portfolio_state["strategyContext"]` 取回冻结字段，构造顶层 `frozenSymbols`、`priceWarmupStartDate`、`auxiliaryWarmupDays`、`benchmark`、`executionAdjustmentMode`，并计算正确的 `strategyCodeHash`。

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_day_contract.py -q`
Expected: FAIL，`ModuleNotFoundError: m.worker.sim_day_contract`。

- [ ] **Step 3: 实现 `sim_day_contract.py`**

实现上表中的全部函数。`initial_strategy_context` 把 `frozen_inputs` 的七个键复制到顶层，把 `declaredStateKeys` 中的 `positionLedger` 按 `positionsPath` 写成空字典。`validated_contract_context` 检查 `"2.0"`、声明结构、至少一个 `positionLedger`、每个声明键存在且可 JSON 序列化、`requiredIndicatorDays`/`auxiliaryWarmupDays` 为正整数；错误抛 `SimDayContractError("STRATEGY_STATE_UNDECLARED", message)`。`validate_frozen_inputs` 先要求 `spec["frozenSymbols"] == spec["symbols"] == context["frozenSymbols"]`，再逐项比较 `frozenParameters`、`priceWarmupStartDate`、`benchmark`、`executionAdjustmentMode`、`datasetFingerprint`、`auxiliaryFingerprint`，不一致抛 `SIM_INPUT_MISMATCH`。`position_ledger_keys` 按 `positionsPath` 读集合，与 `engine.order_manager.positions` 键集合不同抛 `STRATEGY_STATE_MISMATCH`。`effective_auxiliary_days` 返回 `max(spec.auxiliaryWarmupDays, context.auxiliaryWarmupDays, requiredIndicatorDays * 2, 1)`。

- [ ] **Step 4: 运行测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_day_contract.py -q`
Expected: 4 tests PASS。

---

### Task 3: `validate_sim_day_spec` 归一化可选冻结字段

**Files:**
- Modify: `/Users/nan/git/QWeSDK/m/worker/sim_day_spec.py`
- Test: `/Users/nan/git/QWeSDK/tests/worker/test_sim_day_spec.py`

**Interfaces:**
- Consumes: Task 1 契约字段。
- Produces: `validate_sim_day_spec()` 补齐 `frozenSymbols`、`priceWarmupStartDate` ISO date、`auxiliaryWarmupDays=500`，同时保留旧 spec 可读。

- [ ] **Step 1: 写失败测试**

```python
from m.worker.sim_day_spec import validate_sim_day_spec
from tests.worker.sim_day_v2_fixture import v2_initial_state, v2_spec


def test_optional_v2_fields_are_normalized_without_breaking_legacy_spec():
    state = v2_initial_state()
    spec = v2_spec("def initialize(context):\n    pass\ndef handle_data(context, data):\n    pass", "2024-01-02", state)
    validated = validate_sim_day_spec(spec)
    assert validated["frozenSymbols"] == ["AAA"]
    assert validated["priceWarmupStartDate"] == "2023-12-01"
    assert validated["auxiliaryWarmupDays"] == 500
    legacy = {key: value for key, value in spec.items()
              if key not in {"frozenSymbols", "priceWarmupStartDate", "auxiliaryWarmupDays"}}
    assert validate_sim_day_spec(legacy)["warmupDays"] == 60
```

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_day_spec.py -q`
Expected: FAIL，可选字段没有归一化。

- [ ] **Step 3: 实现最小代码**

在 `validate_sim_day_spec()` 返回前加入：

```python
if spec.get("frozenSymbols") is not None:
    frozen = spec["frozenSymbols"]
    if not isinstance(frozen, list) or not frozen or not all(isinstance(item, str) and item for item in frozen):
        raise ValueError("frozenSymbols must be a non-empty string array")
    validated["frozenSymbols"] = list(frozen)
if spec.get("priceWarmupStartDate") is not None:
    validated["priceWarmupStartDate"] = date.fromisoformat(str(spec["priceWarmupStartDate"])).isoformat()
auxiliary_days = int(spec.get("auxiliaryWarmupDays") or 500)
if auxiliary_days < 1:
    raise ValueError("auxiliaryWarmupDays must be positive")
validated["auxiliaryWarmupDays"] = auxiliary_days
```

- [ ] **Step 4: 运行 Gateway 与 spec 测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_day_spec.py gateway/tests/test_gateway_service.py -q`
Expected: PASS，旧 `sim_day` 提交行为不变。

---

### Task 4: 连续回测结果输出 `runtime.resolvedSymbols`

**Files:**
- Modify: `/Users/nan/git/QWeSDK/m/worker/backtest.py`
- Test: `/Users/nan/git/QWeSDK/tests/worker/test_backtest.py`

**Interfaces:**
- Consumes: `run_backtest_spec()` 已解析的 `run_spec["symbols"]`。
- Produces: 成功结果 `runtime.resolvedSymbols` 有序数组，供 Helix 会话创建冻结。

- [ ] **Step 1: 写失败测试**

在 `tests/worker/test_backtest.py` 增加最小测试，复用文件现有 `_run_spec`、`event_stream`、patch `create_data_loader` 的夹具；断言：

```python
def test_success_result_runtime_includes_resolved_symbols(...):
    result = run_backtest_spec(spec, stream)
    assert result["runtime"]["resolvedSymbols"] == ["AAA", "BBB"]
```

若现有夹具不方便构造完整回测，则先提取并测试新增的纯函数 `_resolved_symbols_runtime(run_spec)`，仍必须在 `run_backtest_spec()` 的 `result["runtime"]` 中调用它；测试同时读源码断言 `"resolvedSymbols": _resolved_symbols_runtime(run_spec)` 存在，防止只测 helper。

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_backtest.py -q`
Expected: FAIL，缺 `resolvedSymbols`。

- [ ] **Step 3: 实现最小代码**

在 `backtest.py` 加：

```python
def _resolved_symbols_runtime(run_spec: dict) -> list[str]:
    return [str(symbol) for symbol in (run_spec.get("symbols") or [])]
```

在 `result["runtime"]` 字面量中加入 `"resolvedSymbols": _resolved_symbols_runtime(run_spec),`。

- [ ] **Step 4: 运行测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_backtest.py -q`
Expected: PASS。

---

### Task 5: 日推进 fail-closed 与冻结输入校验

**Files:**
- Modify: `/Users/nan/git/QWeSDK/m/worker/sim_advance.py`
- Test: `/Users/nan/git/QWeSDK/tests/worker/test_sim_advance.py`

**Interfaces:**
- Consumes: Task 2 `SimDayContractError` 与 `v2_spec` 夹具。
- Produces: `run_sim_day_advance_spec()` 对 v2 违规返回结构化 `status=failed`，`portfolioState` 原样保留。

- [ ] **Step 1: 写失败测试**

```python
def test_legacy_empty_strategy_context_fails_closed_without_advancing():
    spec = v2_spec(HOLD_CODE, "2024-01-02", v2_initial_state())
    spec["portfolioState"]["strategyContext"] = {}
    result = run_sim_day_advance_spec(spec, dataset_frames=v2_frames())
    assert result["status"] == "failed"
    assert result["errorCode"] == "STRATEGY_STATE_UNDECLARED"
    assert result["errorMessage"]
    assert result["dayTrades"] == []
    assert result["portfolioState"] == spec["portfolioState"]


def test_frozen_symbol_order_drift_fails_closed():
    spec = v2_spec(HOLD_CODE, "2024-01-02", v2_initial_state())
    spec["frozenSymbols"] = ["AAA", "BBB"]
    result = run_sim_day_advance_spec(spec, dataset_frames=v2_frames())
    assert result["errorCode"] == "SIM_INPUT_MISMATCH"
    assert result["portfolioState"] == spec["portfolioState"]
```

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_advance.py -q`
Expected: FAIL，当前仍返回 `succeeded`。

- [ ] **Step 3: 实现失败结果和校验**

在 `sim_advance.py` 加 `_failed_result(validated, code, message)`，返回 `schemaVersion`、`advanceId`、`sessionId`、`tradeDate`、`status=failed`、`errorCode`、`errorMessage`、`expectedPortfolioStateVersion`、`dayTrades=[]`、`portfolioState=validated["portfolioState"]`、`positionSnapshots=[]`、`warnings=[{"code": code, "message": message}]`、`generatedAt`。在 `run_sim_day_advance_spec()` 开头解析 `parse_portfolio_state()`，调用 `validated_contract_context()` 与 `validate_frozen_inputs()`；把后续执行放进 `try`，捕获 `SimDayContractError` 后返回 `_failed_result`。`DATASET_NOT_READY` 仍返回现有载荷结构，但补 `errorMessage` 和 `generatedAt`。

- [ ] **Step 4: 运行测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_advance.py -q`
Expected: 新增用例 PASS；其他旧用例在 Task 8 统一迁移夹具前允许 FAIL，但必须记录失败原因。

---

### Task 6: 固定行情预热锚点、冻结股票池与 `benchmark`

**Files:**
- Modify: `/Users/nan/git/QWeSDK/m/worker/sim_advance.py`
- Test: `/Users/nan/git/QWeSDK/tests/worker/test_sim_advance_script.py`

**Interfaces:**
- Consumes: Task 3 归一化后的 `priceWarmupStartDate`、`frozenSymbols`。
- Produces: `_warmup_window()` 固定左端点；`build_script_runtime()` 的 `warmup_start_date` 固定；`runtime.parameters` 保持冻结；`run_like["benchmark"]` 供 Task 7。

- [ ] **Step 1: 写失败测试**

在 `test_sim_advance_script.py` 用 `INSPECT_CODE` 抛 `f"{runtime.warmup_start_date}|{runtime.before_start_days}|{runtime.parameters['beforeStartDays']}"`；连续推进 2024-01-02 与 2024-01-03，断言两次都为 `2023-12-01|32|300`，`priceWarmupStartDate` 不变。另写 `SELECT_STOCKS_CODE`，其 `select_stocks()` 抛 `AssertionError("must not resolve universe")`；patch `m.worker.sim_advance.resolve_run_symbols` 为同一断言，推进成功即证明未调用。

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_advance_script.py -q`
Expected: FAIL，当前 `warmup_start_date` 随 `tradeDate` 漂移且会调用 `resolve_run_symbols()`。

- [ ] **Step 3: 实现最小代码**

`_warmup_window()` 优先取 `spec["priceWarmupStartDate"]`：`warmup_start = date.fromisoformat(...)`，再按 `manifest.coverage.start` 钳制；返回 `(warmup_start, (trade_date-warmup_start).days)`。`run_like` 加 `"benchmark": validated.get("benchmark")`；`run_like["symbols"] = list(validated["frozenSymbols"])`；删除 `resolve_run_symbols(run_like, manifest)` 调用。脚本分支：

```python
parameters = dict(validated["parameters"] or {})
parameters["capitalBase"] = capital
warmup_start, effective_before_start_days = _warmup_window(validated, trade_date, manifest)
runtime = build_script_runtime(
    validated["dataset"], {"start": trade_date.isoformat(), "end": trade_date.isoformat()},
    manifest=manifest, data_loader=data_loader, before_start_days=effective_before_start_days,
    symbols=run_like["symbols"], parameters=parameters,
    execution_adjustment_mode=validated.get("executionAdjustmentMode"))
```

不得把 `effective_before_start_days` 写回 `parameters["beforeStartDays"]`。回调分支沿用 `_warmup_window()` 固定左端点。

- [ ] **Step 4: 运行测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_advance_script.py -q`
Expected: 固定锚点与冻结股票池用例 PASS。

---

### Task 7: 冻结辅助数据独立窗口与 fail-closed

**Files:**
- Modify: `/Users/nan/git/QWeSDK/m/worker/sim_advance.py`
- Test: `/Users/nan/git/QWeSDK/tests/worker/test_sim_advance_auxiliary.py`

**Interfaces:**
- Consumes: `backtest.py:_load_frozen_auxiliary_context`、`run_like["benchmark"]`、`requiredIndicatorDays`、`auxiliaryWarmupDays`。
- Produces: `_load_sim_auxiliary_context(spec, manifest, trade_date, run_like, context, auxiliary_frames=None)`；两个引擎分支 `engine.run()` 前写 `engine.context["auxiliary_data"]`。

- [ ] **Step 1: 写失败测试**

```python
def test_auxiliary_context_is_visible_in_initialize():
    code = '''
def initialize(context):
    rows = context["auxiliary_data"]["byRole"]["marketIndexDaily"]["data"]
    raise RuntimeError("rows=%d" % len(rows))
def handle_data(context, data):
    pass
'''.strip()
    spec = v2_spec(code, "2024-01-02", v2_initial_state(auxiliary_components=[index_component()]))
    frames = {"components": [index_component()], "byRole": {"marketIndexDaily": {
        "metadata": index_component(),
        "data": [{"date": "2023-12-01", "code": "000300", "close": 3000}],
    }}}
    with pytest.raises(RuntimeError, match="rows=1"):
        run_sim_day_advance_spec(spec, dataset_frames=v2_frames(), auxiliary_frames=frames)


def test_auxiliary_window_uses_500_days_and_trade_date_as_upper_bound(monkeypatch):
    calls = []
    def fake(run_spec, *, start_date, end_date):
        calls.append((start_date, end_date, run_spec["benchmark"]))
        return {"components": [], "byRole": {}}
    monkeypatch.setattr("m.worker.sim_advance._load_frozen_auxiliary_context", fake)
    spec = v2_spec(HOLD_CODE, "2024-05-14", v2_initial_state(auxiliary_components=[index_component()]))
    result = run_sim_day_advance_spec(spec, dataset_frames=v2_frames("2024-05-14"))
    assert result["status"] == "succeeded"
    assert calls[0][1] == date(2024, 5, 14)
    assert calls[0][2] == "000300.SH"
    assert calls[0][0] == date(2023, 1, 1)  # 500 自然日回推后由 component coverage 钳制


def test_auxiliary_unavailable_fails_closed(monkeypatch):
    def fail(*args, **kwargs):
        raise DatasetContractError("AUXILIARY_DATA_UNAVAILABLE", "query failed")
    monkeypatch.setattr("m.worker.sim_advance._load_frozen_auxiliary_context", fail)
    spec = v2_spec(HOLD_CODE, "2024-01-02", v2_initial_state(auxiliary_components=[index_component()]))
    result = run_sim_day_advance_spec(spec, dataset_frames=v2_frames())
    assert result["errorCode"] == "AUXILIARY_DATA_UNAVAILABLE"
    assert result["portfolioState"] == spec["portfolioState"]
```

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_advance_auxiliary.py -q`
Expected: FAIL，`auxiliary_frames` 参数不存在且未注入数据。

- [ ] **Step 3: 实现辅助窗口**

`run_sim_day_advance_spec(spec, event_stream=None, *, dataset_frames=None, auxiliary_frames=None)`。新增 `_filter_auxiliary_context(context, start_date, end_date)`，按每行 `date` 过滤到 `[start,end]`。新增 `_load_sim_auxiliary_context(...)`：对每个非 `financialMetrics` component 计算 `component_start=max(auxiliary_start, component.coverage.start)`，用只含该 component 的 `run_like` 调 `_load_frozen_auxiliary_context(run_spec, start_date=component_start, end_date=trade_date)`；合并 `components/byRole`；`financialMetrics` 只保留 metadata。`auxiliary_start = max(trade_date - effective_auxiliary_days(context, spec), manifest.coverage.start)`；`DatasetContractError`/`IndexDataError` 转 `SimDayContractError("AUXILIARY_DATA_UNAVAILABLE", ...)`。测试钩子按同一窗口过滤 `auxiliary_frames`。脚本式与回调式构造 engine 后都调用共享 `_finalize_execution_context()` 注入 `engine.context["auxiliary_data"]`。

- [ ] **Step 4: 运行测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_advance_auxiliary.py -q`
Expected: 3 tests PASS，`financialMetrics` 不触发通用查询。

---

### Task 8: 策略状态、前一交易日收盘估值与拒单 warnings

**Files:**
- Modify: `/Users/nan/git/QWeSDK/m/worker/sim_advance.py`
- Modify: `/Users/nan/git/QWeSDK/tests/worker/test_sim_advance.py`
- Modify: `/Users/nan/git/QWeSDK/tests/worker/test_sim_advance_script.py`

**Interfaces:**
- Consumes: Task 2 `position_ledger_keys()`、Task 7 `_finalize_execution_context()`。
- Produces: `_mark_seeded_portfolio_at_previous_close(engine, raw_data, trade_date)`、`_rejected_order_warnings(engine)`；成功结果 `warnings` 数组。

- [ ] **Step 1: 写失败测试**

新增 `tests/worker/test_sim_advance_state.py`：
1. `test_strategy_state_round_trip`：v2 callback 策略用 `persist_get/persist_set` 维护 `test_ledger`，首日买 AAA，次日 spec 用首日 `portfolioState`，断言 `test_ledger["buys"] == 2` 且持仓键不为空。
2. `test_state_mismatch_and_undeclared_fail_closed`：把 context 中 `turtle_state.positions` 改成 `{"BBB": 100}`，断言 `STRATEGY_STATE_MISMATCH`；删 `declaredStateKeys`，断言 `STRATEGY_STATE_UNDECLARED`。
3. `test_rejected_orders_become_warnings`：现金 1000 买 100 万股，断言 `warnings[0]["code"] == "ORDER_REJECTED"`、`message.startswith("[ORDER_REJECTED]")`、`symbol=="AAA"`、`side=="buy"`、`quantity==1000000`，且无 `price` 字段。
4. `test_seeded_total_value_uses_previous_close`：seed 100 股 `avgPrice=10`，目标日前一交易日 `close=12`、目标日 `open=20`；策略在 `initialize` 用 `persist_set` 记录 `context["portfolio"]["total_value"]`，断言结果里为 `cash + 1200`，不是 `cash + 2000` 或 `cash + 1000`。
5. `test_missing_history_emits_position_mark_fallback`：无前一交易日 bar，断言 warning `POSITION_MARK_FALLBACK` 且 `total_value` 保持 `avgPrice` 估值。

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_advance_state.py -q`
Expected: FAIL，当前未校验台账、使用 `avgPrice`、无 warnings。

- [ ] **Step 3: 实现共享执行上下文**

`_finalize_execution_context(engine, validated, parsed, declarations, trade_date, raw_data)` 完成：设置 `engine.context["persist"] = dict(parsed["strategy_context"])`；设置 `engine.context["parameters"] = dict(validated["parameters"])`；注入 `auxiliary_data`；对每个 `positionLedger` 调 `position_ledger_keys(context, decl, engine.order_manager.positions)`；调 `_mark_seeded_portfolio_at_previous_close()`；设置 `capture_strategy_context=True`、`close_positions_on_finish=False`。脚本分支保留 `_configure_script_engine()` 的其他职责，回调分支也调用同一函数。`_mark_seeded_portfolio_at_previous_close()` 从 `engine.execution_data or engine.data` 读 `close`，取 `< trade_date` 的最后一根有效 bar；缺历史用 `order_manager.avgPrices` 并追加 `POSITION_MARK_FALLBACK` warning；覆盖 `context["portfolio"]["cash"]/["positions"]/["total_value"]`。`_rejected_order_warnings(engine)` 从 `engine.orders` 的 `status=="rejected"` 生成最多 50 条，超出合并一条；只用 `stock_code/amount/message` 映射，message 前缀为 `[ORDER_REJECTED]`。成功结果与 `raw.get("warnings")` 合并去重，无拒单也固定输出数组。

- [ ] **Step 4: 迁移既有夹具并运行全部日推进测试**

把 `tests/worker/test_sim_advance.py`、`test_sim_advance_script.py` 的 `empty_state/script_state/sim_spec/script_spec` 替换为 Task 2 `v2_initial_state/v2_spec`；保留每个原有用例的日期、frames、策略代码与断言，只把 `strategyContext={}` 和 `warmupDays=5` 改为 v2 冻结字段。特别是 `test_script_warmup_start_is_clamped_to_dataset_coverage` 的期望改为 `2023-12-01|32|300`。

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_advance*.py -q`
Expected: 所有既有及新增用例 PASS。

---

### Task 9: 发布新版海龟策略源码与能力声明

**Files:**
- Create: `/Users/nan/git/QWeSDK/examples/turtle_trend_qwesdk_v7.py`
- Create: `/Users/nan/git/QWeSDK/examples/turtle_trend_qwesdk_v7.parameter_schema.json`
- Create: `/Users/nan/git/turtle_trend_qwesdk_v7.py` 同步副本
- Test: `/Users/nan/git/QWeSDK/tests/worker/test_turtle_v7_state.py`

**Interfaces:**
- Consumes: `/Users/nan/git/turtle_trend_qwesdk_v6.py` 的入场/出场/择时/仓位公式。
- Produces: `STRATEGY_VERSION="turtle_trend_qwesdk_v7"`、`persist_get/persist_set` 状态台账、`close_positions_on_finish=False`、参数 schema 中 `strategyStateContractVersion/declaredStateKeys/requiredIndicatorDays/auxiliaryWarmupDays`。

- [ ] **Step 1: 写失败测试**

用 `load_script_module()` 加载 v7 源码；构造带 `persist={"turtle_state":{"positions":{"AAA":{"shares":100,...}}},...}` 的 context，调 `initialize(context)`，断言 `context["persist"]["turtle_state"]["positions"]` 仍有 AAA；设置模块 `_SIGNALS` 为一个空信号日、`_PARAMS` 为最小参数，调 `handle_data()`，断言 `persist["turtle_state"]["signalDays"] == 1` 且源码中 `context["turtle_state"]` 不再作为状态来源。另断言 `main()` 构造的 `TraderV2` 参数 `close_positions_on_finish=False`。

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_turtle_v7_state.py -q`
Expected: FAIL，v7 文件不存在。

- [ ] **Step 3: 从 v6 复制并做最小状态改造**

复制 v6，改 `STRATEGY_VERSION`。加入 `from m.core.portfolio_state import persist_get, persist_set` 与 `_state(context)`：从 `persist_get(context,"turtle_state",None)` 恢复，缺 `positions` 时建空台账并 `persist_set`。`initialize()` 调 `_state(context)`，保留 MA200 辅助序列初始化。`handle_data()` 开头 `state = _state(context)`；所有 `context["turtle_state"]` 与 `_exposure_limit_shares()` 内状态引用改为 `state` 或 `_state(context)`；正常结束前 `persist_set(context,"turtle_state",state)`；卖出失败不删除台账的既有语义不变。`after_backtest()` 用 `_state(context)` 只读。`main()` 的 `TraderV2(...)` 显式传 `close_positions_on_finish=False`。不改动 `_build_signals()`、`_market_trend_scale()`、入场/出场/加仓/仓位公式和参数默认值。参数 schema JSON 复制 v6 `StrategyParams` 字段，并加入四个契约声明键。

- [ ] **Step 4: 运行测试并比对算法函数**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_turtle_v7_state.py -q`
Expected: PASS。用 `python - <<'PY'` 读 v6/v7，去掉版本、import、`_state`、`initialize`、`handle_data`、`after_backtest`、`main` 包装后，比较 `_build_signals`、`_market_trend_scale`、`_unit_shares`、`_exposure_limit_shares`、`_submit_buy`、`_submit_sell` 的 AST `ast.dump`，差异只允许状态读取与 `persist_set` 写入；输出差异清单并记录。

---

### Task 10: Helix 契约模块与会话创建冻结

**Files:**
- Create: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorParityContract.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorSessionService.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/simulator/SimulatorParityContractTest.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/simulator/SimulatorSessionServiceTest.java`

**Interfaces:**
- Consumes: `BacktestRunSnapshot.requestSnapshot()`、`BacktestResultRepository.findByRunId()`、Task 1 契约字段。
- Produces: `SimulatorSessionService.create()` 写入冻结 `symbols`、`parameters`、`dataset.frozenSourceVersion/frozenManifestHash`、`portfolioState.strategyContext`。

- [ ] **Step 1: 写失败测试**

`SimulatorParityContractTest` 断言 `datasetFingerprint`、`auxiliaryFingerprint`、`initialStrategyContext` 的平铺结构，以及缺 `strategyStateContractVersion`、非法 `declaredStateKeys`、缺 `requiredIndicatorDays` 抛 `SimulatorValidationException`。`SimulatorSessionServiceTest` 增加 `@Mock BacktestResultRepository results`，`setUp` 中把服务改为新构造器并默认让 `findByRunId("bt_1")` 返回含 `runtime.resolvedSymbols=["000001","000002"]` 的结果；`succeededRun()` 快照加入 `parameterSchema` 能力声明、`parameters={"beforeStartDays":300,"entryWindow":20}`、`dateRange.start=2024-01-02`、`dataset.coverageStart=2023-01-01`。新增断言：

```java
assertThat(captor.getValue().symbols()).containsExactly("000001", "000002");
assertThat(captor.getValue().parameters()).containsEntry("beforeStartDays", 300);
assertThat(captor.getValue().dataset()).containsEntry("frozenSourceVersion", "1");
assertThat(captor.getValue().portfolioState().get("strategyContext"))
    .isInstanceOf(Map.class);
assertThat(strategyContext(captor.getValue())).containsEntry("contextStateVersion", "2.0")
    .containsEntry("priceWarmupStartDate", "2023-03-08");
```

另写三个拒绝用例：无 `resolvedSymbols`、无能力声明、能力声明缺少 `positionLedger`。

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/Helix && ./scripts/helix-java21.sh mvn -f backend -Dtest=SimulatorParityContractTest,SimulatorSessionServiceTest test`
Expected: FAIL，类不存在/构造器不匹配。

- [ ] **Step 3: 实现 Java 契约与创建逻辑**

`SimulatorParityContract` 提供 `initialStrategyContext(...)`、`validateDeclarations(...)`、`datasetFingerprint(Map)`、`auxiliaryFingerprint(Map)`、`requiredIndicatorDays(Map)`、`auxiliaryWarmupDays(Map)`；字符串拼接规则与 Task 2 完全一致；用 `String.valueOf(value)` 且 null 归一为 `""`。`SimulatorSessionService` 增加 `BacktestResultRepository results`，保留全部旧构造器委托到新构造器；从 `snapshot.parameterSchema` 读能力声明，缺省时回退 `snapshot.parameters`；从结果 `runtime.resolvedSymbols` 取有序股票池，缺失拒绝；`priceWarmupStartDate=max(dateRange.start - beforeStartDays, datasetCoverageStart/catalog coverageStart)`；把 `frozenSourceVersion`、`frozenManifestHash` 写入 dataset；用完整来源参数 `parameters`、冻结股票池、契约指纹和声明构造初始 `strategyContext`；`initialPortfolioState(BigDecimal, Map)` 新重载写该 context，旧 `initialPortfolioState(BigDecimal)` 保留给旧测试。

- [ ] **Step 4: 运行测试**

Run: `cd /Users/nan/git/Helix && ./scripts/helix-java21.sh mvn -f backend -Dtest=SimulatorParityContractTest,SimulatorSessionServiceTest test`
Expected: PASS。

---

### Task 11: Helix 逐日发出冻结字段与失败回调护栏

**Files:**
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorAdvanceService.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/simulator/SimulatorAdvanceServiceTest.java`

**Interfaces:**
- Consumes: `SimulatorSessionRecord.portfolioState().strategyContext` 的冻结字段。
- Produces: `SimDaySpec` 的可选字段；成功 warnings 写入风险事件；新错误码失败不落账。

- [ ] **Step 1: 写失败测试**

用现有 `prepareAndAttachAdvanceForJob` 或反射调用 `buildSimDaySpec()` 捕获 spec，构造含 v2 `strategyContext` 的 session，断言：

```java
assertThat(spec).containsEntry("frozenSymbols", List.of("000001", "000002"))
    .containsEntry("priceWarmupStartDate", "2023-03-08")
    .containsEntry("auxiliaryWarmupDays", 500)
    .containsEntry("benchmark", "000300.SH");
assertThat(parameters(spec)).containsEntry("beforeStartDays", 300);
```

再断言 `parameters.beforeStartDays` 不会随 `tradeDate` 改写。新增 `acceptSucceededWritesOrderRejectedRiskEvents()`：成功回调 `warnings=[{"code":"ORDER_REJECTED","message":"[ORDER_REJECTED] 资金不足"}]`，verify `ledger.insertRiskEvents(...)` 捕获列表中 message 以前缀开头。新增三条失败回调 `AUXILIARY_DATA_UNAVAILABLE`、`SIM_INPUT_MISMATCH`、`STRATEGY_STATE_UNDECLARED`，断言 `markFailed` code 正确且 `updatePortfolioState` 从未调用。

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/Helix && ./scripts/helix-java21.sh mvn -f backend -Dtest=SimulatorAdvanceServiceTest test`
Expected: FAIL，spec 没有冻结字段。

- [ ] **Step 3: 实现 `buildSimDaySpec()`**

检测 `portfolioState.strategyContext.contextStateVersion == "2.0"` 时：`parameters = copy(session.parameters())` 不调用 `derivedWarmupDays()` 的 mutating 版本；`spec.put("frozenSymbols", session.symbols())`、`priceWarmupStartDate`、`auxiliaryWarmupDays` 从 context 取；`benchmark` 与 `executionAdjustmentMode` 优先取 context 冻结值；`warmupDays` 按 `ChronoUnit.DAYS.between(priceWarmupStartDate, tradeDate)` 单独计算，不改 parameters；`effectiveDataset()` 保留 `frozenSourceVersion/frozenManifestHash` 并继续按 pinned auxiliary component 重建。无 v2 context 的旧会话仍走旧路径、不偷偷补声明，让 QWeSDK 返回 `STRATEGY_STATE_UNDECLARED`。`accept()` 保持现有 warnings/失败分支，不新增数据库字段。

- [ ] **Step 4: 运行测试**

Run: `cd /Users/nan/git/Helix && ./scripts/helix-java21.sh mvn -f backend -Dtest=SimulatorAdvanceServiceTest test`
Expected: PASS。

---

### Task 12: 前端拒单提示与旧会话指引

**Files:**
- Modify: `/Users/nan/git/Helix/frontend/src/pages/SimulatorSessions.js`
- Test: `/Users/nan/git/Helix/frontend/src/pages/SimulatorSessions.test.js`

**Interfaces:**
- Consumes: `riskEvents[].advanceId/message`、`advance.errorCode`、`dayTradeCount`。
- Produces: `当日有委托但无成交`；`STRATEGY_STATE_UNDECLARED` 文案 `请从新版策略新建会话重跑`。

- [ ] **Step 1: 写失败测试**

在 `SimulatorSessions.test.js` 增加：
1. `mockDetailSession({asofDate:'2026-10-09'})`，`getAdvance` 返回 SUCCEEDED、`listTrades` 为空、`listRiskEvents` 返回同 advanceId 且 message `[ORDER_REJECTED] 资金不足`，断言页面出现 `当日有委托但无成交`。
2. 另一次 riskEvents 属于其他 `advanceId`，断言不出现该文案。
3. 推进历史加入 `errorCode:'STRATEGY_STATE_UNDECLARED'`，断言展示 `请从新版策略新建会话重跑`。

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/Helix && CI=true npm --prefix frontend test -- --watchAll=false --runTestsByPath src/pages/SimulatorSessions.test.js`
Expected: FAIL，文案不存在。

- [ ] **Step 3: 实现最小代码**

`ADVANCE_ERROR_HINT` 增加四个 v2 错误码；`advanceErrorText()` 对 `STRATEGY_STATE_UNDECLARED` 优先返回 `请从新版策略新建会话重跑`，并附后端 errorMessage。新增 `ORDER_REJECTED_PREFIX = '[ORDER_REJECTED]'` 与 `currentAdvanceRejections = useMemo(...)`，只保留 `riskEvent.advanceId === advance.id` 且 message 以前缀开头的事件；在「本次推进」成功卡片中，当 `dayTradeCount === 0 && currentAdvanceRejections.length > 0` 时显示 `<Text type="warning">当日有委托但无成交，请查看风控事件</Text>`。风险 Tab 继续按 `advanceId` 过滤，**不改** `help/ErrorCodes.js`。

- [ ] **Step 4: 运行测试**

Run: `cd /Users/nan/git/Helix && CI=true npm --prefix frontend test -- --watchAll=false --runTestsByPath src/pages/SimulatorSessions.test.js`
Expected: PASS。

---

### Task 13: 文档、OpenAPI 描述与双仓摘要

**Files:**
- Modify: `/Users/nan/git/Helix/docs/current/api/openapi.yaml`
- Modify: `/Users/nan/git/Helix/docs/Helix-设计文档.html`
- Create: `/Users/nan/git/QWeSDK/docs/superpowers/specs/2026-11-13-simulator-backtest-parity-summary.md`

**Interfaces:**
- Consumes: v2.1 spec §11。
- Produces: 可追溯设计索引与机器契约说明；OpenAPI 只有 description 变化。

- [ ] **Step 1: 写文档检查测试/命令**

新增 QWeSDK `tests/contract/test_simulator_day_v2_docs.py`，断言摘要文件包含 `contracts/simulator-day/v2`、`contextStateVersion=2.0`、`STRATEGY_STATE_UNDECLARED`、`priceWarmupStartDate`；断言 Helix OpenAPI 的 `SimulatorAdvanceResult.warnings` description 含 `ORDER_REJECTED`，且不新增 `SimulatorSession` 响应 properties。用 Python 文本读取，不引入 YAML 依赖。

- [ ] **Step 2: 运行失败检查**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/contract/test_simulator_day_v2_docs.py -q`
Expected: FAIL。

- [ ] **Step 3: 写文档**

`openapi.yaml` 仅修改 `SimulatorAdvanceResult.warnings` 与 `errorCode` 的 description，列出 v2 warning code 与四个 fail-closed 错误码；不改 required/properties。`docs/Helix-设计文档.html` 在「现行设计文档」对应主题追加一张卡片，包含契约路径、状态声明、固定预热、辅助窗口、拒单可见性、存量会话不可修复和实施验收索引；不整份重写。QWeSDK 摘要文档写同一设计摘要、版本兼容、验证命令与 Helix spec 路径。

- [ ] **Step 4: 运行文档检查与生成物零结构差异检查**

Run:

```bash
cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/contract/test_simulator_day_v2_docs.py -q
cd /Users/nan/git/Helix && npm --prefix frontend run generate:api
git -C /Users/nan/git/Helix diff -- frontend/src/generated/helix-api.d.ts
```

Expected: 文档检查 PASS；generated client 无结构 diff，若有仅因用户既有改动，需明确区分。

---

### Task 14: 信号+成交一致性回归护栏

**Files:**
- Create: `/Users/nan/git/QWeSDK/tests/worker/test_sim_backtest_parity.py`

**Interfaces:**
- Consumes: `build_script_runtime()`、`_FrameDataLoader()`、`run_sim_day_advance_spec(..., dataset_frames, auxiliary_frames)`、v2 测试夹具。
- Produces: 连续回测与逐日推进的逐日信号、成交序列、cash/positions 对齐护栏。

- [ ] **Step 1: 写失败测试**

构造 2 只股票、12 个交易日、固定 `priceWarmupStartDate` 与合成 auxiliary rows 的内存夹具；内置策略不定义 `select_stocks()`，用 `persist_get/persist_set` 写 `signal_log` 与持仓台账，按 `auxiliary_data` 中截至 `current_datetime` 的指数 `close` 相对前值决定买/卖，成交用当日 `open`。连续侧用 `build_script_runtime(..., data_loader=_FrameDataLoader(frames), before_start_days=(start-anchor).days)`，调策略 `main(runtime)`，设 `close_positions_on_finish=False`，注入同一 v2 `strategyContext` 与 auxiliary context 后 `engine.run()`。模拟侧逐日调用 `run_sim_day_advance_spec(spec, dataset_frames=frames, auxiliary_frames=aux_context)`，把前一日结果的 `portfolioState` 作为下一日输入。断言：

```python
assert [row["signal"] for row in continuous_state["signal_log"]] == [
    row["signal"] for row in simulator_state["signal_log"]]
assert normalize(continuous_trades) == normalize(simulator_trades)
assert continuous_state["cash"] == simulator_state["cash"]
assert continuous_state["positions"] == simulator_state["positions"]
```

显式断言连续 engine 和测试策略 `main()` 都设置 `close_positions_on_finish=False`；断言 spec 的 `frozenSymbols`、`parameters`、`priceWarmupStartDate`、`benchmark`、`executionAdjustmentMode` 每天都相同。

- [ ] **Step 2: 运行失败测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_backtest_parity.py -q`
Expected: FAIL，展示当前辅助/状态/预热分叉。

- [ ] **Step 3: 修复暴露的实现缺口**

只改 Task 2～8 的生产代码，不修改断言来迁就实现；每修一处重跑该测试直至 PASS。若 `TraderV2` 连续侧末日仍强制平仓，检查测试策略是否正确传 `close_positions_on_finish=False`，不得改 `TraderV2` 通用行为。

- [ ] **Step 4: 运行测试**

Run: `cd /Users/nan/git/QWeSDK && ./.venv/bin/python -m pytest tests/worker/test_sim_backtest_parity.py -q`
Expected: PASS，逐日信号、成交、cash/positions 全部一致。

---

### Task 15: 全量本地验证

**Files:** 不新增生产代码；运行验证命令并按结果修复。

- [ ] **Step 1: QWeSDK 全量相关测试**

```bash
cd /Users/nan/git/QWeSDK
./.venv/bin/python -m pytest tests/worker/test_sim_advance*.py tests/worker/test_sim_day_contract.py tests/worker/test_sim_day_spec.py tests/worker/test_sim_backtest_parity.py tests/worker/test_turtle_v7_state.py tests/worker/test_backtest.py tests/contract/test_simulator_day_v2*.py gateway/tests/test_gateway_service.py -q
git diff --check
```

Expected: 0 failures；`git diff --check` exit 0。

- [ ] **Step 2: Helix 验证**

```bash
cd /Users/nan/git/Helix
git diff --check
CI=true npm --prefix frontend test -- --watchAll=false
npm --prefix frontend run typecheck
npm --prefix frontend run build
./scripts/helix-java21.sh mvn -f backend test
./scripts/helix-java21.sh mvn -f backend verify
/Users/nan/git/Helix/scripts/verify-simulator-day-contract.sh
```

Expected: 全部 exit 0；若任何一项因既有用户改动失败，记录命令、完整错误和是否属于本任务。

- [ ] **Step 3: 全链路门禁（可用时）**

Run: `cd /Users/nan/git/Helix && ./tests/run-release-gate.sh quick`
Expected: PASS；依赖缺失则输出 `BLOCKED` 与缺失项，不以单测冒充真实链路成功。

---

### Task 16: 本地/dev 页面验收

**Files:** 不修改生产代码；只在本地/dev 创建测试策略/回测/会话并操作页面。禁止生产写入。

**Interfaces:**
- Consumes: 本地 `http://127.0.0.1:3002`、Java `8082`、Gateway `8090`、PostgreSQL/Redis/ClickHouse/Worker；必须使用更新后的 QWeSDK Worker 代码。
- Produces: 页面截图/文本证据：新策略回测、新会话逐日推进、买卖、持仓、收益曲线、风险事件；旧会话 fail-closed 提示。

- [ ] **Step 1: 确认本地链路代码版本**

用 `docker inspect qwesdk-worker` 检查挂载/安装路径；若容器不直接挂载 `/Users/nan/git/QWeSDK`，把本任务新增/修改的 `m/worker/*.py`、`m/core/portfolio_state.py`（如有）、`examples/turtle_trend_qwesdk_v7.py` 同步到容器内对应路径并重启 `qwesdk-worker`。确认 Gateway 也加载更新后的 `m/worker/sim_day_spec.py`。Java 后端用 `./scripts/helix-java21.sh mvn -f backend spring-boot:run` 在独立端口启动或重启本地 8082；前端用 `VITE_HELIX_JAVA_API_TARGET=http://127.0.0.1:<java-port> npm --prefix frontend run start -- --port <frontend-port>` 指向新 Java。记录实际端口，不打印密钥。

- [ ] **Step 2: 准备本地测试策略与输入**

用现有本地会话/测试账号，通过页面或本仓 API 创建/发布 v7 策略版本，`parameterSchema` 使用 `examples/turtle_trend_qwesdk_v7.parameter_schema.json`；用同资金、同 dateRange、同数据集版本跑一次新回测，确认结果 `runtime.resolvedSymbols`。用该回测创建模拟会话，显式 `startDate` 设为回测区间首个可推进交易日。只写本地 dev 数据，不写 prod。

- [ ] **Step 3: CUA 页面操作**

用 `mcp__cua_repl__js` 第一次调用只执行 `await cua.getState();`，读取文档后选择/打开已登录的本地浏览器标签；进入模拟会话详情，逐日点「推进一天」直到至少出现 1 笔买入和 1 笔卖出，检查「本次推进」成交笔数、现金/持仓、收益曲线、风控 Tab。若页面没有登录态，使用本地测试账号通过页面登录；不得猜测、打印或写入密钥。刷新页面确认成交/收益/持仓仍来自后端而非前端临时状态。

- [ ] **Step 4: 旧会话与拒单证据**

用一个 `strategyContext={}` 的本地存量测试会话点推进，确认页面出现 `请从新版策略新建会话重跑` 且没有新的成功推进；用低资金测试会话触发拒单，确认「当日有委托但无成交」与风控事件 `[ORDER_REJECTED]`。若本地缺少工具链、账号、ready 数据集或更新后的 Worker，明确标为 `BLOCKED`，列出缺失依赖，不宣称页面通过。

- [ ] **Step 5: 汇总证据**

列出每仓改动文件、测试结果、页面证据（日期、会话 ID、成交笔数、页面文案）、未验证项和 `BLOCKED` 项；明确「没有生产写入、没有 commit/push/deploy」。

---

## Self-Review

- **Spec coverage:** §6.1 契约由 Task 1/2/3 覆盖；§6.1.1 冻结输入由 Task 5/6/10/11 覆盖；§6.2 辅助窗口由 Task 7 覆盖；§6.3 策略状态由 Task 8/9 覆盖；§6.4 前一交易日收盘估值与 §6.5 拒单由 Task 8/12 覆盖；§6.6 错误码由 Task 5/7/11 覆盖；§7 Helix/页面由 Task 10/11/12 覆盖；§8 单测/一致性护栏/页面验收由 Task 14/15/16 覆盖；§9 顺序由 Task 编号体现；§11 文档由 Task 13 覆盖。
- **Placeholder scan:** 无 TBD/TODO/「以后实现」/「类似上文」；每个代码步骤都有具体断言或实现动作；页面验收给了明确的依赖、操作和判定标准。
- **Type consistency:** `contextStateVersion`、`declaredStateKeys`、`requiredIndicatorDays`、`auxiliaryWarmupDays`、`priceWarmupStartDate`、`frozenSymbols`、`datasetFingerprint`、`auxiliaryFingerprint`、`runtime.resolvedSymbols`、`ORDER_REJECTED`、四个 fail-closed 错误码在契约、Python、Java、前端、测试中名称一致；`SimDayContractError.code` 与 `SimulatorAdvanceResult.errorCode` 一致。
- **Execution handoff:** 用户已明确「继续改代码」并要求实现后页面测试；按 `executing-plans` 的 Inline Execution 执行，不另问执行方式，不派子代理，不自动提交。
