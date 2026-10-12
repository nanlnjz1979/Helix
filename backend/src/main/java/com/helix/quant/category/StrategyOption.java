package com.helix.quant.category;

/**
 * 策略选择项：给「把策略归入类别」的挑选器用的最小字段集。
 *
 * <p>只暴露管理分类所需的 id/名称/归属人/状态，不返回策略代码或版本内容。</p>
 *
 * @param ownerName 归属人显示名；用户名与邮箱都为空时为 null
 */
public record StrategyOption(
        String id,
        String name,
        String ownerName,
        String status,
        String strategyType) { }
