package com.helix.quant.congestion;

import java.util.List;

/**
 * 板块机会筛选快照。
 *
 * <p>数据来自 stockdata 的只读契约（{@code sw-candidates-v1}），Helix 只做
 * 契约校验与透传，不在服务端重算任何规则或分位——口径必须只有一份。</p>
 *
 * @param asOf       实际使用的交易日；请求日不是交易日时由 stockdata 回退
 * @param industries 当日价格向上的板块（预热/启动/主升）
 * @param stocks     候选个股，按「不拥挤 → 涨幅温和 → 其余 → 已过热」排序
 * @param summary    截断前的真实计数
 * @param thresholds 本次请求使用的阈值与规则开关
 */
public record SwCandidatesSnapshot(
        String asOf,
        List<SwCandidateIndustry> industries,
        List<SwCandidateStock> stocks,
        SwCandidateSummary summary,
        SwCandidateThresholds thresholds) {

    public SwCandidatesSnapshot {
        industries = industries == null ? List.of() : List.copyOf(industries);
        stocks = stocks == null ? List.of() : List.copyOf(stocks);
    }
}
