package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

public record AdminAlert(
        OffsetDateTime generatedAt,
        Summary summary,
        List<Item> alerts) {

    public AdminAlert {
        summary = summary == null ? new Summary(0, 0, 0) : summary;
        alerts = alerts == null ? List.of() : List.copyOf(alerts);
    }

    public record Summary(int critical, int warning, int info) { }

    public record Item(
            String code,
            String severity,
            String title,
            String description,
            String source,
            String recommendedAction) { }
}
