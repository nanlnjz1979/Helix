package com.helix.quant.entitlement;

import java.math.BigDecimal;

/**
 * 校验并归一化后的计费规则，是 {@link AdminPointsPricingRequest} 的领域形态。
 *
 * <p>各金额字段均已 {@code setScale(4)}（积分保留 4 位小数）；{@code quoteTtlSeconds} 为必填正整数（秒）。</p>
 *
 * @param basePoints               基础积分
 * @param perDateDayPoints         按天计费单价
 * @param perMillionCapitalPoints  按资金（每百万元）计费单价
 * @param minimumPoints            最低积分
 * @param quoteTtlSeconds          报价有效期（秒）
 */
public record AdminPointsPricingRule(
        BigDecimal basePoints,
        BigDecimal perDateDayPoints,
        BigDecimal perMillionCapitalPoints,
        BigDecimal minimumPoints,
        int quoteTtlSeconds) {
}
