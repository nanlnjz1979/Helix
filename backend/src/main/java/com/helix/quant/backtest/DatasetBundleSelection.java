package com.helix.quant.backtest;

/**
 * 回测实际选中的组合数据集引用。
 *
 * <p>用户提交的是组合包（{@code cn-all-in-one}），但 QWeSDK 执行的是展开后的
 * 叶数据集。本记录只进入 Helix 的审计快照，让「这次回测用了哪一版组合包」
 * 可追溯；RunSpec 本身仍指向展开出的主数据集，不新增跨仓库协议字段。</p>
 */
public record DatasetBundleSelection(
        String id,
        String version,
        String bundleHash) {
}
