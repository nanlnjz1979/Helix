package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 授权（权益）质量总览：人员类别、分配与例外的健康统计及派生问题列表。
 *
 * @param generatedAt 快照生成时间
 * @param categories  人员类别统计
 * @param assignments 类别分配统计
 * @param overrides   临时权益例外统计
 * @param issues      派生的问题列表
 */
public record AdminEntitlementQuality(
        OffsetDateTime generatedAt,
        Categories categories,
        Assignments assignments,
        Overrides overrides,
        List<Issue> issues) {

    public AdminEntitlementQuality {
        issues = issues == null ? List.of() : List.copyOf(issues);
    }

    /** 人员类别：missingPolicy 指 active 类别缺少当前策略版本（无法安全计算权益）。 */
    public record Categories(long active, long draft, long disabled, long missingPolicy) { }

    /** 类别分配：usersWithoutActiveCategory 指没有任何有效人员类别的用户数。 */
    public record Assignments(long active, long expired, long usersWithoutActiveCategory) { }

    /** 临时权益例外：expiringNext7Days 指未来 7 天内到期的例外数。 */
    public record Overrides(long active, long expiringNext7Days) { }

    /** 单条问题：severity 取值 critical/warning，count 为受影响数量。 */
    public record Issue(String code, String severity, long count, String description) { }
}
