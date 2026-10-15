"""海龟趋势策略（QWeSDK 脚本式，可直接粘贴到回测策略界面）。

策略口径
--------
1. 每只股票独立计算海龟信号，不做板块轮动，也不使用预测未来的价格。
2. 在交易日 T 开盘下单的信号，只使用 T 之前已经收盘的日线：
   收盘突破过去 20 日最高价买入，收盘跌破过去 10 日最低价卖出。
3. ATR(20) 记为 N；每个单位的风险预算是账户净值的 0.5%，止损为入场价 - 2N，
   价格每上涨 0.5N 最多加仓一个单位，单只股票最多 4 个单位。
4. A 股约束：只做多、数量向下取整到 100 股；停牌或缺少开盘价时跳过并记录原因。
5. 仓位护栏：N/价格 > 15% 视为行情数据异常并拒单；总仓位 90% 与单票 20% 上限
   按策略自身成交台账校验（含当日已成交买单），低于 0.2 个单位的买单视为尘埃单放弃。

为什么使用脚本式入口
----------------------
回调式入口通常只把回测区间本身交给策略，20 日突破和 ATR(20) 在区间开头没有
足够历史。脚本式入口的 ``main(runtime)`` 可以读取含预热期的完整面板，先生成
「下一交易日执行」的信号，再由 TraderV2 按日期执行。因此 ``beforeStartDays``
至少要覆盖 60 个自然日，建议在回测界面设置为 120 或 180。
建议覆盖 180 个自然日；如果回测界面不填写 ``beforeStartDays``，Worker 会自动使用 180。

股票池
------
本示例通过 ``select_stocks()`` 自动解析沪深 300 成分股。Worker 会在加载行情前调用
这个函数，因此回测界面里即使传入了其他股票池，也会以沪深 300 为准。成分股通过
QWeSDK 当前的 ClickHouse 数据访问接口读取，不把当前 300 只代码硬编码进源码，避免
代码长期过期。

注意：如果数据服务只提供最新成分股映射，回测使用的是“当前成分股回看历史”的口径，
并非严格的历史时点成分股；日志和回测报告应明确这个数据口径。
"""

from datetime import date
from datetime import date, datetime
import math

from m.data_access.clickhouse import configured_clickhouse_loader
from m.trader.trader_v2 import TraderV2


STRATEGY_VERSION = "turtle_trend_qwesdk_v2"
PANEL_FIELDS = ["open", "high", "low", "close", "volume"]


class StrategyConfigurationError(ValueError):
    """可安全显示在回测日志中的策略配置错误。"""


def select_stocks():
    """返回沪深 300 成分股，供 Worker 在读取行情前解析股票池。

    ``select_stocks`` 必须返回字符串列表或带 ``code`` 的字典列表。直接调用当前
    ClickHouse 数据契约的指数成分接口，避免旧版 ``m.selector`` 引入额外的 duckdb
    依赖，也避免交易所、ST 和申万行业三张旧表的交集误把股票池筛空。
    """
    return configured_clickhouse_loader().load_index_constituents("000300", max_symbols=5000)


class StrategyParams:
    """参数编辑器可识别的默认值；运行时实际值来自 runtime.parameters。"""

    def __init__(self):
        # 数据预热由回测运行配置使用，策略本身也会检查实际拿到的历史长度。
        self.beforeStartDays = 180
        self.entryWindow = 20       # 突破过去多少个交易日最高价入场
        self.exitWindow = 10        # 跌破过去多少个交易日最低价离场
        self.atrWindow = 20         # ATR 的交易日窗口，N
        self.stopAtrMultiple = 2.0  # 止损距离 = 2N
        self.addAtrMultiple = 0.5   # 每上涨 0.5N 加一个单位
        self.maxUnits = 4            # 单只股票最多持有的单位数
        self.riskPerUnit = 0.005     # 每个单位承担账户净值的 0.5% 风险
        self.maxPositions = 10       # 最多同时持有多少只股票
        self.maxPositionWeight = 0.20  # 单只股票最大名义仓位
        self.maxTotalExposure = 0.90    # 组合最大总仓位，保留现金缓冲


def _number(value):
    """把 None、NaN、无穷大和字符串数字统一为正浮点；无效值返回 None。"""
    try:
        result = float(value)
    except (TypeError, ValueError):
        return None
    if not math.isfinite(result) or result <= 0:
        return None
    return result


def _as_date(value):
    """兼容 datetime/date/pandas Timestamp/ISO 字符串。"""
    # pandas.Timestamp 同时属于 datetime/date 的兼容层；先取 Python date，
    # 否则它会原样流入后续的 date 比较，触发 Timestamp/date 类型错误。
    if isinstance(value, datetime):
        return value.date()
    if isinstance(value, date):
        return value
    if hasattr(value, "date"):
        return value.date()
    return date.fromisoformat(str(value)[:10])


def _parameter(parameters, name, default, minimum, maximum, number_type=int):
    """读取并夹紧参数，避免用户输入 0 或极大值让策略静默失效。"""
    raw = (parameters or {}).get(name, default)
    try:
        value = number_type(raw)
    except (TypeError, ValueError):
        value = default
    return max(minimum, min(maximum, value))


def _read_parameters(parameters):
    """把界面参数转换为内部参数；名称与 StrategyParams 保持一致。"""
    return {
        "entryWindow": _parameter(parameters, "entryWindow", 20, 5, 250),
        "exitWindow": _parameter(parameters, "exitWindow", 10, 2, 250),
        "atrWindow": _parameter(parameters, "atrWindow", 20, 5, 250),
        "stopAtrMultiple": _parameter(
            parameters, "stopAtrMultiple", 2.0, 0.5, 10.0, float
        ),
        "addAtrMultiple": _parameter(
            parameters, "addAtrMultiple", 0.5, 0.1, 5.0, float
        ),
        "maxUnits": _parameter(parameters, "maxUnits", 4, 1, 10),
        "riskPerUnit": _parameter(
            parameters, "riskPerUnit", 0.005, 0.0005, 0.05, float
        ),
        "maxPositions": _parameter(parameters, "maxPositions", 10, 1, 200),
        "maxPositionWeight": _parameter(
            parameters, "maxPositionWeight", 0.20, 0.01, 1.0, float
        ),
        "maxTotalExposure": _parameter(
            parameters, "maxTotalExposure", 0.90, 0.10, 1.0, float
        ),
    }


def _row_value(row, field):
    """同时支持 pandas Series、namedtuple 和普通字典行。"""
    if row is None:
        return None
    try:
        value = row.get(field)
    except AttributeError:
        value = getattr(row, field, None)
    return _number(value)


def _panel_to_bars(panel, symbols):
    """把面板转成 {股票: {日期: OHLCV}}，并丢弃无效价格行。"""
    bars = {str(symbol): {} for symbol in symbols}
    if panel is None or getattr(panel, "empty", True):
        return bars

    for row in panel.itertuples(index=False):
        symbol = str(getattr(row, "code", ""))
        if symbol not in bars:
            continue
        current_date = _as_date(getattr(row, "date", None))
        close = _row_value(row, "close")
        high = _row_value(row, "high")
        low = _row_value(row, "low")
        if close is None or high is None or low is None or high < low:
            continue
        bars[symbol][current_date] = {
            "open": _row_value(row, "open"),
            "high": high,
            "low": low,
            "close": close,
            "volume": _row_value(row, "volume"),
        }
    return bars


def _true_range(bar, previous_close):
    """计算 Wilder ATR 所需的 True Range。"""
    if previous_close is None:
        return bar["high"] - bar["low"]
    return max(
        bar["high"] - bar["low"],
        abs(bar["high"] - previous_close),
        abs(bar["low"] - previous_close),
    )


def _atr(history, window):
    """使用截至上一交易日的最近 window 个 TR，避免把执行日数据带入信号。"""
    if len(history) < window:
        return None
    ranges = [item["tr"] for item in history[-window:]]
    if any(value is None for value in ranges):
        return None
    value = sum(ranges) / float(window)
    return value if value > 0 else None


def _build_signals(bars, symbols, start_date, end_date, params):
    """生成按执行日索引的信号。

    循环顺序很关键：先用 history 产生当天开盘信号，再把当天的 bar 追加进 history。
    这样即使面板同时包含预热数据和回测数据，也不会发生未来函数。
    """
    all_dates = sorted({
        current_date
        for symbol in symbols
        for current_date in bars[symbol]
    })
    histories = {str(symbol): [] for symbol in symbols}
    signals = {}

    for current_date in all_dates:
        day_signal = {"entries": [], "exits": [], "metrics": {}}
        for symbol in symbols:
            symbol = str(symbol)
            history = histories[symbol]
            if history:
                previous_close = history[-1]["close"]
                atr = _atr(history, params["atrWindow"])
                # history 最后一根是 T-1 的 K 线；突破价必须来自 T-2 及更早的
                # N 根 K 线，不能把 T-1 自身的 high/low 放进比较窗口。
                reference_history = history[:-1]
                entry_slice = reference_history[-params["entryWindow"]:]
                exit_slice = reference_history[-params["exitWindow"]:]
                entry_high = (
                    max(item["high"] for item in entry_slice)
                    if len(entry_slice) == params["entryWindow"] else None
                )
                exit_low = (
                    min(item["low"] for item in exit_slice)
                    if len(exit_slice) == params["exitWindow"] else None
                )
                day_signal["metrics"][symbol] = {
                    "close": previous_close,
                    "atr": atr,
                    "entryHigh": entry_high,
                    "exitLow": exit_low,
                }
                if atr is not None and entry_high is not None and previous_close >= entry_high:
                    day_signal["entries"].append({
                        "symbol": symbol,
                        "close": previous_close,
                        "atr": atr,
                        "breakoutPct": previous_close / entry_high - 1.0,
                    })
                if exit_low is not None and previous_close <= exit_low:
                    day_signal["exits"].append({
                        "symbol": symbol,
                        "close": previous_close,
                        "atr": atr,
                        "reason": "跌破过去%d日最低价" % params["exitWindow"],
                    })

            bar = bars[symbol].get(current_date)
            if bar is not None:
                previous_close = history[-1]["close"] if history else None
                history.append({
                    "date": current_date,
                    "open": bar["open"],
                    "high": bar["high"],
                    "low": bar["low"],
                    "close": bar["close"],
                    "tr": _true_range(bar, previous_close),
                })

        if start_date <= current_date <= end_date:
            # 先处理退出，再按突破强度处理入场，保证计划顺序稳定且可审计。
            day_signal["entries"].sort(
                key=lambda item: (-item["breakoutPct"], item["symbol"])
            )
            day_signal["exits"].sort(key=lambda item: item["symbol"])
            signals[current_date] = day_signal
    return signals, all_dates


def _position_volume(order, symbol):
    """读取当前持仓股数；没有持仓时返回 0。"""
    position = order.get_position(symbol) or {}
    try:
        return max(0, int(float(position.get("volume", 0) or 0)))
    except (TypeError, ValueError):
        return 0


def _lot_floor(value):
    """A 股买卖数量统一向下取整到 100 股。"""
    return max(0, int(float(value) / 100.0) * 100)


MIN_UNIT_FRACTION = 0.2      # 低于 0.2 个单位的买单视为尘埃单，直接放弃
MAX_ATR_PRICE_RATIO = 0.15   # N/价格 超过 15% 视为行情数据异常（A 股正常日波动远低于此）


def _portfolio_value(context):
    """读取账户总值；缺失或非法时返回 0，由调用方放弃交易。"""
    try:
        return float(context.get("portfolio", {}).get("total_value", 0) or 0)
    except (TypeError, ValueError):
        return 0.0


def _atr_outlier(price, atr):
    """ATR 相对价格异常偏高说明 N 已被坏数据污染，用它定仓位只会得到尘埃单。"""
    if price is None or atr is None or price <= 0 or atr <= 0:
        return True
    return atr / price > MAX_ATR_PRICE_RATIO


def _min_unit_shares(unit):
    """尘埃单阈值：低于该数量的买入直接放弃，避免 100 股级别的噪音订单。"""
    return max(100, _lot_floor(unit * MIN_UNIT_FRACTION))


def _unit_shares(context, price, atr, params):
    """按风险预算计算一个 N 单位的股数，并受单票仓位上限约束。"""
    if price is None or atr is None or price <= 0 or atr <= 0:
        return 0
    total_value = _portfolio_value(context)
    if total_value <= 0:
        return 0

    risk_budget = total_value * params["riskPerUnit"]
    shares_by_risk = risk_budget / atr
    shares_by_position = total_value * params["maxPositionWeight"] / price
    return _lot_floor(min(shares_by_risk, shares_by_position))


def _exposure_limit_shares(context, data, symbol, price, params):
    """返回在总仓位上限内最多还能买的股数。

    敞口按策略自身持仓台账（含当日已成交的买单）以当日开盘价估算，不依赖引擎
    持仓快照的更新时点——此前同日连续开仓时快照滞后，导致 90% 总仓位被突破。
    """
    if price is None or price <= 0:
        return 0
    total_value = _portfolio_value(context)
    if total_value <= 0:
        return 0
    current_exposure = 0.0
    for held_symbol, position in context["turtle_state"]["positions"].items():
        held_price = _row_value(data.get(held_symbol), "open")
        if held_price is None:
            held_price = float(position.get("avgPrice", 0) or 0)
        current_exposure += int(position.get("shares", 0)) * held_price
    available_value = total_value * params["maxTotalExposure"] - current_exposure
    return _lot_floor(max(0.0, available_value) / price)


def _submit_buy(context, data, symbol, quantity, reason):
    """下买单并返回成交结果；统一输出交易日志。"""
    price = _row_value(data.get(symbol), "open")
    if price is None:
        print("[turtle] %s 买入跳过: 当日缺少有效开盘价" % symbol)
        return False, price
    quantity = _lot_floor(quantity)
    if quantity <= 0:
        print("[turtle] %s 买入跳过: 计算股数不足 100 股" % symbol)
        return False, price
    result = context["order"].buy(symbol, price, quantity)
    if result.get("success"):
        print("[turtle] 买入 %s 数量=%d 价格=%.2f 原因=%s" % (symbol, quantity, price, reason))
        return True, price
    print("[turtle] %s 买入失败: %s" % (symbol, result.get("message", "未知原因")))
    return False, price


def _submit_sell(context, data, symbol, quantity, reason):
    """下卖单并返回成交结果；止损无法成交时保留状态供下一日重试。"""
    price = _row_value(data.get(symbol), "open")
    if price is None:
        print("[turtle] %s 卖出跳过: 当日缺少有效开盘价，下一日继续检查" % symbol)
        return False
    quantity = _lot_floor(quantity)
    if quantity <= 0:
        return False
    result = context["order"].sell(symbol, price, quantity)
    if result.get("success"):
        print("[turtle] 卖出 %s 数量=%d 价格=%.2f 原因=%s" % (symbol, quantity, price, reason))
        return True
    print("[turtle] %s 卖出失败: %s；持仓状态保留" % (symbol, result.get("message", "未知原因")))
    return False


def initialize(context):
    """初始化只建立运行状态；指标和信号已在 main(runtime) 中完成。"""
    context["turtle_state"] = {
        "positions": {},  # symbol -> entryPrice / n / unitShares / units / lastAddPrice
        "tradeCount": 0,
        "signalDays": 0,
    }
    context["turtle_held"] = []
    print("[turtle] 初始化完成；信号使用前一交易日收盘，成交使用当日开盘")


def handle_data(context, data):
    """按预计算信号执行：先卖出，再开新仓，最后处理加仓。"""
    current_date = _as_date(context.get("current_datetime"))
    signal = (_SIGNALS or {}).get(current_date)
    if signal is None:
        return

    state = context["turtle_state"]
    held = state["positions"]
    params = _PARAMS
    events = []
    state["signalDays"] += 1
    metrics = signal["metrics"]

    # 1) 退出优先：先处理 10 日低点退出和 2N 止损，释放现金后再考虑买入。
    exit_reasons = {
        item["symbol"]: item["reason"] for item in signal["exits"]
    }
    for symbol, position in list(held.items()):
        metric = metrics.get(symbol)
        if metric is None:
            continue
        stop_price = position["entryPrice"] - params["stopAtrMultiple"] * position["n"]
        if metric["close"] <= stop_price:
            exit_reasons[symbol] = "收盘触发 %.1fN 止损" % params["stopAtrMultiple"]
        reason = exit_reasons.get(symbol)
        if reason is None:
            continue
        quantity = _position_volume(context["order"], symbol)
        if quantity and _submit_sell(context, data, symbol, quantity, reason):
            del held[symbol]
            state["tradeCount"] += 1
            events.append("卖出%s" % symbol)

    # 2) 已有持仓加仓：每次只增加一个 N 单位，最多 maxUnits。
    for symbol, position in list(held.items()):
        metric = metrics.get(symbol)
        if metric is None or metric["atr"] is None:
            continue
        if position["units"] >= params["maxUnits"]:
            continue
        add_level = position["lastAddPrice"] + params["addAtrMultiple"] * position["n"]
        if metric["close"] < add_level:
            continue
        price = _row_value(data.get(symbol), "open")
        if price is None:
            continue  # 无开盘价无法下单，_submit_buy 也会跳过
        unit = position["unitShares"]
        allowed = _exposure_limit_shares(context, data, symbol, price, params)
        # 单票总市值同样受 maxPosition 约束：此前只裁剪单笔订单，
        # 金字塔加仓后持仓市值会突破 20% 上限。
        total_value = _portfolio_value(context)
        cap_shares = 0
        if total_value > 0:
            cap_shares = _lot_floor(max(
                0.0, total_value * params["maxPositionWeight"] / price
                - int(position.get("shares", 0))))
        quantity = min(unit, allowed, cap_shares)
        if quantity <= 0:
            if allowed <= 0:
                print("[turtle] %s 加仓跳过: 总仓位已达到 %.0f%%" %
                      (symbol, params["maxTotalExposure"] * 100.0))
            else:
                print("[turtle] %s 加仓跳过: 单票仓位已达 %.0f%% 上限" %
                      (symbol, params["maxPositionWeight"] * 100.0))
            continue
        if quantity < _min_unit_shares(unit):
            print("[turtle] %s 加仓跳过: 剩余额度不足 %.1f 个单位（仅可买 %d 股），放弃尘埃加仓" %
                  (symbol, MIN_UNIT_FRACTION, quantity))
            continue
        ok, execution_price = _submit_buy(context, data, symbol, quantity,
                                          "上涨 %.1fN 加仓（第%d/%d单位）" %
                                          (params["addAtrMultiple"], position["units"] + 1,
                                           params["maxUnits"]))
        if ok:
            old_shares = int(position.get("shares", 0))
            position["shares"] = old_shares + quantity
            position["avgPrice"] = ((position.get("avgPrice", 0) * old_shares
                                     + execution_price * quantity)
                                    / max(1, position["shares"]))
            position["units"] += 1
            position["lastAddPrice"] = execution_price
            state["tradeCount"] += 1
            events.append("加仓%s" % symbol)

    # 3) 新突破入场：退出完成后按突破幅度排序，并限制最大持仓数。
    for entry in signal["entries"]:
        symbol = entry["symbol"]
        if symbol in held:
            continue
        if len(held) >= params["maxPositions"]:
            break
        price = _row_value(data.get(symbol), "open")
        if _atr_outlier(price, entry["atr"]):
            print("[turtle] %s 入场跳过: N=%.2f 相对价格 %.2f 异常偏高（N/价格>%.0f%%），"
                  "疑似行情数据问题" %
                  (symbol, entry["atr"] or 0.0, price or 0.0,
                   MAX_ATR_PRICE_RATIO * 100.0))
            continue
        unit = _unit_shares(context, price, entry["atr"], params)
        allowed = _exposure_limit_shares(context, data, symbol, price, params)
        quantity = min(unit, allowed)
        if quantity <= 0:
            print("[turtle] %s 入场跳过: 资金/仓位上限不足一个单位" % symbol)
            continue
        if quantity < _min_unit_shares(unit):
            print("[turtle] %s 入场跳过: 剩余额度不足 %.1f 个单位（仅可买 %d 股）" %
                  (symbol, MIN_UNIT_FRACTION, quantity))
            continue
        ok, execution_price = _submit_buy(
            context, data, symbol, quantity,
            "收盘突破过去%d日最高价（突破%.2f%%）" %
            (params["entryWindow"], entry["breakoutPct"] * 100.0),
        )
        if ok:
            held[symbol] = {
                "entryPrice": execution_price,
                "n": entry["atr"],
                "unitShares": quantity,
                "units": 1,
                "lastAddPrice": execution_price,
                "shares": quantity,
                "avgPrice": execution_price,
            }
            state["tradeCount"] += 1
            events.append("买入%s" % symbol)

    context["turtle_held"] = sorted(held)
    if signal["entries"] or signal["exits"] or events:
        print("[turtle] %s 前收盘信号: 突破候选=%d 退出候选=%d 执行=%s 持仓=%s" %
              (current_date, len(signal["entries"]), len(signal["exits"]),
               ",".join(events) or "无（可能受涨跌停/资金/价格限制）",
               ",".join(sorted(held)) or "空仓"))
    else:
        # 每个执行日都给出一条摘要，回测界面可以区分“没有信号”和“策略没有运行”。
        print("[turtle] %s 无突破/退出信号；当前持仓=%s" %
              (current_date, ",".join(sorted(held)) or "空仓"))


def after_backtest(context):
    """输出最终状态，便于在回测界面判断是否真的产生了策略交易。"""
    state = context.get("turtle_state", {})
    # TraderV2 默认会在 after_backtest 前按最后一根 K 线强制平仓，所以这里同时
    # 输出策略状态和实际账户状态，避免把“策略原本想持有”误报成“账户仍持有”。
    target_held = context.get("turtle_held", [])
    actual_held = sorted(
        symbol for symbol, position in context["order"].get_all_positions().items()
        if int(float((position or {}).get("volume", 0) or 0)) > 0
    )
    print("[turtle] 回测结束: 信号日=%d 策略订单批次=%d 策略目标持仓=%s 实际账户持仓=%s" %
          (state.get("signalDays", 0), state.get("tradeCount", 0),
           ",".join(target_held) if target_held else "空仓",
           ",".join(actual_held) if actual_held else "空仓"))


def _noop(*_args, **_kwargs):
    return None


# main 写入这两个模块变量，避免把上下文闭包交给 Worker；每次源码执行都是独立模块。
_SIGNALS = {}
_PARAMS = {}


def main(runtime):
    """加载预热行情、预计算信号，并返回 QWeSDK TraderV2 引擎。"""
    symbols = [str(symbol) for symbol in (runtime.symbols or ())]
    if not symbols:
        raise StrategyConfigurationError("海龟策略没有股票池，请在回测界面选择股票池或传入 symbols")

    params = _read_parameters(runtime.parameters)
    required_history = max(
        params["entryWindow"], params["exitWindow"], params["atrWindow"]
    )
    panel = runtime.load_panel(symbols, PANEL_FIELDS)
    bars = _panel_to_bars(panel, symbols)
    usable_symbols = [symbol for symbol in symbols if bars[symbol]]
    if not usable_symbols:
        raise StrategyConfigurationError("股票池没有可用 OHLC 行情，请检查数据集覆盖和复权方式")

    signals, all_dates = _build_signals(
        bars, usable_symbols, runtime.start_date, runtime.end_date, params
    )
    warmup_days = sum(1 for current_date in all_dates if current_date < runtime.start_date)
    if warmup_days < required_history:
        raise StrategyConfigurationError(
            "海龟策略预热不足：区间前只有 %d 个交易日，需要至少 %d 个；"
            "请把 beforeStartDays 调大，建议设置为 180。" %
            (warmup_days, required_history)
        )

    data = {
        symbol: panel[panel["code"].astype(str) == symbol]
        .sort_values("date", kind="mergesort")
        .reset_index(drop=True)
        for symbol in usable_symbols
    }

    global _SIGNALS, _PARAMS
    _SIGNALS = signals
    _PARAMS = params

    print("[turtle] version=%s；股票=%d/%d；面板交易日=%d；预热交易日=%d" %
          (STRATEGY_VERSION, len(usable_symbols), len(symbols), len(all_dates), warmup_days))
    print("[turtle] 参数: entry=%d exit=%d ATR=%d stop=%.1fN add=%.1fN maxUnits=%d "
          "risk=%.2f%% maxPositions=%d maxPosition=%.0f%% exposure=%.0f%%" %
          (params["entryWindow"], params["exitWindow"], params["atrWindow"],
           params["stopAtrMultiple"], params["addAtrMultiple"], params["maxUnits"],
           params["riskPerUnit"] * 100.0, params["maxPositions"],
           params["maxPositionWeight"] * 100.0, params["maxTotalExposure"] * 100.0))
    print("[turtle] 规则: T 日开盘成交的信号只使用 T-1 及更早收盘；多头、100 股整数倍、"
          "卖出优先；总仓位与单票上限按成交后台账校验；N/价格>%.0f%% 拒单；"
          "低于 %.1f 个单位的买单放弃" %
          (MAX_ATR_PRICE_RATIO * 100.0, MIN_UNIT_FRACTION))
    print("[turtle] 信号计划: %d 个执行日，区间 %s 至 %s" %
          (len(signals), runtime.start_date, runtime.end_date))

    return TraderV2(
        data=data,
        start_date=runtime.start_date,
        end_date=runtime.end_date,
        initialize=initialize,
        before_trading_start=_noop,
        handle_data=handle_data,
        handle_tick=_noop,
        handle_trade=_noop,
        handle_order=_noop,
        after_trading=_noop,
        after_backtest=after_backtest,
        capital_base=float(runtime.parameters.get("capitalBase", 1000000)),
        frequency="daily",
        order_price_field_buy="open",
        order_price_field_sell="open",
        benchmark="000300.SH",
        plot_charts=False,
        backtest_only=True,
        m_name="turtle_trend_qwesdk_v2",
    )
