package com.helix.quant.admin;

public interface AdminEntitlementQualityRepository {
    Aggregates load();

    record Aggregates(long activeCategories, long draftCategories, long disabledCategories,
                      long categoriesMissingPolicy, long activeAssignments, long activeOverrides,
                      long expiringOverrides, long expiredAssignments, long usersWithoutActiveCategory) { }
}
