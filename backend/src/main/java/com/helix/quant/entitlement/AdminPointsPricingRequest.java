package com.helix.quant.entitlement;

import java.math.BigDecimal;

/**
 * 管理员提交的计费规则草稿请求（尚未校验的原始形态）。
 *
 * <p>金额字段单位为积分，要求非负且最多 4 位小数；{@code quoteTtlSeconds} 为报价有效期（秒）。</p>
 *
 * @param basePoints               每次回测的基础积分
 * @param perDateDayPoints         按回测区间天数计费的单价
 * @param perMillionCapitalPoints  按资金规模（每百万元）计费的单价
 * @param minimumPoints            单次计费的最低积分下限
 * @param quoteTtlSeconds          报价有效期（秒），1~86400
 * @param reason                   调整理由，写入审计日志，最长 500 字符
 */
public record AdminPointsPricingRequest(
        BigDecimal basePoints,
        BigDecimal perDateDayPoints,
        BigDecimal perMillionCapitalPoints,
        BigDecimal minimumPoints,
        Integer quoteTtlSeconds,
        String reason) {
}
