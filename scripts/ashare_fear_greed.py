#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
A股恐惧贪婪指数（Fear & Greed Index）
=====================================
每日收盘后采集 6 个分项，做 250 日历史分位标准化，加权合成 0-100 分。

分项构成（权重可调）：
  1. breadth      市场广度   = 上涨家数 / (上涨+下跌)          来源: 乐咕乐股  权重 0.22
  2. limit        涨停净强度 = (真实涨停-真实跌停)/(真实涨停+真实跌停) 来源: 乐咕乐股  权重 0.18
  3. activity     市场活跃度 = 乐咕"活跃度"字段(%)              来源: 乐咕乐股  权重 0.12
  4. margin_ratio 融资买入占比 = (沪融资买入额(元)+深融资买入额(亿元)*1e8) / 两市成交额(元)
                                                        来源: 沪深两融 + EM 指数  权重 0.18
  5. ma20_bias    20日均线乖离 = 上证收盘 / MA20 - 1         来源: EM 指数行情  权重 0.20
  6. volume_ratio 量能比     = 两市成交额 / 20日均成交额       来源: EM 指数行情  权重 0.10

标准化：
  - 有 >=60 个历史样本：当前值在近 250 交易日窗口的历史分位 × 100
  - 冷启动（<60 样本）：按各分项的经验区间线性映射

用法：
  python3 ashare_fear_greed.py collect   # 采集今日数据（追加历史，幂等）
  python3 ashare_fear_greed.py show      # 只输出最新指数，不采集
  python3 ashare_fear_greed.py backfill  # 回填可回溯的分项（乖离/量能/两融）
"""
import sys
import time
import warnings
from datetime import datetime, timedelta
from pathlib import Path

warnings.filterwarnings("ignore")

import akshare as ak
import pandas as pd


def retry(fn, n=3, delay=3):
    """东财/乐咕偶发断连，简单重试。"""
    last = None
    for i in range(n):
        try:
            return fn()
        except Exception as e:
            last = e
            time.sleep(delay * (i + 1))
    raise last

BASE = Path(__file__).resolve().parent / "data" / "fear_greed"
HIST_CSV = BASE / "history.csv"
PCT_WINDOW = 250      # 历史分位窗口（交易日）
MIN_SAMPLES = 60      # 分位数模式所需最少样本数，否则进入冷启动规则映射

WEIGHTS = {
    "breadth": 0.22,
    "limit": 0.18,
    "activity": 0.12,
    "margin_ratio": 0.18,
    "ma20_bias": 0.20,
    "volume_ratio": 0.10,
}

# 冷启动经验区间：(下界, 上界)，超出则截断
COLD_START_RANGE = {
    "breadth": (0.30, 0.70),
    "limit": (-0.60, 0.60),
    "activity": (5.0, 25.0),
    "margin_ratio": (0.05, 0.14),
    "ma20_bias": (-0.05, 0.08),
    "volume_ratio": (0.6, 1.6),
}

BANDS = [
    (20, "极度恐慌"),
    (40, "恐慌"),
    (60, "中性"),
    (80, "贪婪"),
    (101, "极度贪婪"),
]


def band_label(score: float) -> str:
    for upper, label in BANDS:
        if score < upper:
            return label
    return BANDS[-1][1]


# ---------------------------------------------------------------- 采集器

def fetch_activity() -> dict:
    """乐咕乐股：广度 / 涨停净强度 / 活跃度（当日快照）"""
    df = retry(ak.stock_market_activity_legu)
    v = dict(zip(df["item"], df["value"]))
    up, down = float(v["上涨"]), float(v["下跌"])
    zt, dt = float(v["真实涨停"]), float(v["真实跌停"])
    date = str(v["统计日期"])[:10]
    return {
        "date": date,
        "breadth": up / (up + down) if (up + down) > 0 else None,
        "limit": (zt - dt) / (zt + dt) if (zt + dt) > 0 else None,
        "activity": float(str(v["活跃度"]).replace("%", "").strip()),
    }


def fetch_index_series(days: int = 300) -> pd.DataFrame:
    """腾讯源指数：上证收盘 → 20日乖离；amount(实为成交量) → 量能比。
    完整历史序列，避免依赖易被限流的东财接口。"""
    tx = retry(lambda: ak.stock_zh_index_daily_tx(symbol="sh000001"))
    df = tx.rename(columns={"amount": "vol"})[["date", "close", "vol"]].copy()
    df["ma20_bias"] = df["close"] / df["close"].rolling(20).mean() - 1
    df["volume_ratio"] = df["vol"] / df["vol"].rolling(20).mean()
    return df[["date", "ma20_bias", "volume_ratio"]].tail(days)


def fetch_turnover(date_str: str) -> float:
    """某交易日股票成交总额（元）：上交所官网 + 深交所官网（均为股票口径，与融资买入额匹配）"""
    ymd = date_str.replace("-", "")
    total = 0.0
    try:
        sse = retry(lambda: ak.stock_sse_deal_daily(date=ymd))
        row = sse[sse["单日情况"] == "成交金额"]
        total += float(row["股票"].iloc[0]) * 1e8  # 亿元 → 元
    except Exception:
        pass
    try:
        szse = retry(lambda: ak.stock_szse_summary(date=ymd))
        row = szse[szse["证券类别"] == "股票"]
        total += float(row["成交金额"].iloc[0])  # 元
    except Exception:
        pass
    return total if total > 0 else None


def fetch_margin_ratio(trade_dates: list) -> dict:
    """融资买入占比 = (沪+深融资买入额) / 当日股票成交总额。
    两融 T+1 披露，只对最近<=3个有数据的交易日计算（控制官网接口调用量）。"""
    end = datetime.now().strftime("%Y%m%d")
    start = (datetime.now() - timedelta(days=20)).strftime("%Y%m%d")
    try:
        sse = retry(lambda: ak.stock_margin_sse(start_date=start, end_date=end))
        sse_buy = {str(d): float(x) for d, x in zip(sse["信用交易日期"], sse["融资买入额"])}  # 元
    except Exception:
        sse_buy = {}
    szse_buy = {}
    for d in trade_dates[-8:]:
        try:
            m = retry(lambda dd=d: ak.stock_margin_szse(date=dd.strftime("%Y%m%d")))
            if len(m):
                szse_buy[d.strftime("%Y-%m-%d")] = float(m["融资买入额"].iloc[0]) * 1e8  # 亿元→元
        except Exception:
            continue
    out = {}
    for d in reversed(trade_dates):
        key = d.strftime("%Y-%m-%d")
        sse_v, szse_v = sse_buy.get(d.strftime("%Y%m%d")), szse_buy.get(key)
        if sse_v is None or szse_v is None:
            continue
        amount = fetch_turnover(key)
        if amount:
            out[key] = (sse_v + szse_v) / amount
        if len(out) >= 3:
            break
    return out


# ---------------------------------------------------------------- 标准化与合成

def pct_score(key: str, hist_series: pd.Series, x) -> float:
    """历史分位 → 0-100；样本不足时用冷启动经验区间。"""
    if x is None or pd.isna(x):
        return None
    hist = hist_series.dropna()
    if len(hist) >= MIN_SAMPLES:
        return float((hist < x).mean() * 100)
    lo, hi = COLD_START_RANGE[key]
    return float(min(max((x - lo) / (hi - lo), 0), 1) * 100)


def compose(today_row: dict, hist: pd.DataFrame) -> tuple:
    """按权重合成 0-100 分。缺失分项自动降权。"""
    total, wsum = 0.0, 0.0
    detail = {}
    for key, w in WEIGHTS.items():
        s = pct_score(key, hist[key] if key in hist else pd.Series(dtype=float), today_row.get(key))
        detail[key] = None if s is None else round(s, 1)
        if s is not None:
            total += s * w
            wsum += w
    score = total / wsum if wsum > 0 else None
    return score, detail


# ---------------------------------------------------------------- 主流程

def load_history() -> pd.DataFrame:
    if HIST_CSV.exists():
        return pd.read_csv(HIST_CSV, dtype={"date": str})
    return pd.DataFrame(columns=["date"] + list(WEIGHTS))


def save_history(df: pd.DataFrame):
    BASE.mkdir(parents=True, exist_ok=True)
    df.to_csv(HIST_CSV, index=False)


def collect():
    hist = load_history()

    # 1. 行情序列（含历史，供乖离/量能及分位参照）
    idx = fetch_index_series()

    # 2. 当日快照（乐咕）
    act = fetch_activity()
    today = act["date"]

    # 3. 两融占比（对最近<=3个可得交易日计算）
    trade_dates = [d for d in pd.to_datetime(idx["date"]).tolist()][-10:]
    margin_map = fetch_margin_ratio(trade_dates)

    # 4. 组装今日（或快照日）行；乖离/量能直接取行情序列当日值
    idx_by_date = idx.set_index(idx["date"].astype(str))
    row = {
        "date": today,
        "breadth": act["breadth"],
        "limit": act["limit"],
        "activity": act["activity"],
        "margin_ratio": margin_map.get(today),
        "ma20_bias": float(idx_by_date["ma20_bias"].get(today, float("nan"))),
        "volume_ratio": float(idx_by_date["volume_ratio"].get(today, float("nan"))),
    }

    # 5. 追加历史（幂等）+ 回填近 10 日可得的乖离/量能/两融
    hist = hist.set_index("date")
    for d, vals in idx_by_date.tail(10).iterrows():
        d = str(d)
        if d not in hist.index:
            hist.loc[d] = {k: None for k in WEIGHTS}
        hist.loc[d, "ma20_bias"] = vals["ma20_bias"]
        hist.loc[d, "volume_ratio"] = vals["volume_ratio"]
        if d in margin_map:
            hist.loc[d, "margin_ratio"] = margin_map[d]
    if today not in hist.index:
        hist.loc[today] = {k: None for k in WEIGHTS}
    for k in ["breadth", "limit", "activity", "margin_ratio"]:
        v = row[k]
        if v is not None:
            hist.loc[today, k] = v
    hist = hist.reset_index().sort_values("date").reset_index(drop=True)
    save_history(hist)

    # 6. 合成今日分数
    score, detail = compose(row, hist)
    print(f"日期: {today}  （乐咕快照日，非今日则为最近交易日）")
    for k, v in detail.items():
        print(f"  {k:<14} 分位分: {v}")
    if score is None:
        print("指数: 数据不足")
    else:
        print(f"指数: {score:.1f}  [{band_label(score)}]  权重有效覆盖 {sum(w for k, w in WEIGHTS.items() if detail[k] is not None):.2f}")


def show():
    hist = load_history()
    if hist.empty:
        print("尚无历史数据，请先执行 collect")
        return
    last = hist.iloc[-1]
    score, detail = compose(last.to_dict(), hist.iloc[:-1])
    print(f"日期: {last['date']}")
    if score is None:
        print("指数: 数据不足")
    else:
        print(f"指数: {score:.1f}  [{band_label(score)}]")
    print(f"历史样本数: {len(hist)}")


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "collect"
    if cmd == "collect":
        collect()
    elif cmd == "show":
        show()
    elif cmd == "backfill":
        print("回填逻辑已内置于 collect（近 10 日乖离/量能/两融自动补齐）；广度/涨停/活跃度仅能从部署日起累积。")
    else:
        print(__doc__)
