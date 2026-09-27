package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

public record AdminEntitlementQuality(
        OffsetDateTime generatedAt,
        Categories categories,
        Assignments assignments,
        Overrides overrides,
        List<Issue> issues) {

    public AdminEntitlementQuality {
        issues = issues == null ? List.of() : List.copyOf(issues);
    }

    public record Categories(long active, long draft, long disabled, long missingPolicy) { }

    public record Assignments(long active, long expired, long usersWithoutActiveCategory) { }

    public record Overrides(long active, long expiringNext7Days) { }

    public record Issue(String code, String severity, long count, String description) { }
}
