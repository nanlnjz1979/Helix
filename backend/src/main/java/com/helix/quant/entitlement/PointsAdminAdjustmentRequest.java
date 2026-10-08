package com.helix.quant.entitlement;

import java.util.List;

/**
 * 管理员批量积分调整请求体。
 *
 * @param reason 调整理由，写入审计日志，最长 500 字符
 * @param items  调整条目，1~100 条且不得重复用户
 */
public record PointsAdminAdjustmentRequest(String reason, List<PointsAdminAdjustmentItem> items) {
}
