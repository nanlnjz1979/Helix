package com.helix.quant.congestion;

import java.util.List;

/**
 * 申万行业成分股快照。
 *
 * @param date              行情所属交易日
 * @param level             行业层级：1 / 2
 * @param industry          行业中文名
 * @param parent            二级行业所属一级行业；一级行业为空串
 * @param constituentCount  行业成员总数
 * @param quotedCount       有当日行情且可计算当日涨跌幅的成员数
 * @param summary           行业汇总
 * @param stocks            成分股行情，默认按当日涨跌幅从强到弱
 */
public record SwConstituentsSnapshot(
        String date,
        String level,
        String industry,
        String parent,
        int constituentCount,
        int quotedCount,
        SwConstituentSummary summary,
        List<SwConstituentStock> stocks) {

    public SwConstituentsSnapshot {
        stocks = stocks == null ? List.of() : List.copyOf(stocks);
    }
}
