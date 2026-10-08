package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;

/** 管理员告警汇总：summary 为按严重级别统计，alerts 为明细列表（均为不可变副本）。 */
public record AdminAlert(
        OffsetDateTime generatedAt,
        Summary summary,
        List<Item> alerts) {

    public AdminAlert {
        summary = summary == null ? new Summary(0, 0, 0) : summary;
        alerts = alerts == null ? List.of() : List.copyOf(alerts);
    }

    /** 告警数量统计：critical/warning/info。 */
    public record Summary(int critical, int warning, int info) { }

    /** 单条告警：severity 取值 critical/warning/info。 */
    public record Item(
            String code,
            String severity,
            String title,
            String description,
            String source,
            String recommendedAction) { }
}
