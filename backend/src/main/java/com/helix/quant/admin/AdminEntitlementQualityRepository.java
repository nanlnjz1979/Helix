package com.helix.quant.admin;

/** 授权质量总览的数据读取端口。 */
public interface AdminEntitlementQualityRepository {
    /** 加载授权质量聚合值（字段含义见 {@link AdminEntitlementQuality} 各嵌套记录注释）。 */
    Aggregates load();

    record Aggregates(long activeCategories, long draftCategories, long disabledCategories,
                      long categoriesMissingPolicy, long activeAssignments, long activeOverrides,
                      long expiringOverrides, long expiredAssignments, long usersWithoutActiveCategory) { }
}
