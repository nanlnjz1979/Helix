package com.helix.quant.admin;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 管理端策略只读详情。
 *
 * <p>只返回**当前生效版本**（{@code current_version_id}）的内容，不返回全部历史版本源码；列表接口不返回源码/参数。</p>
 */
public record AdminStrategyDetail(
        String id,
        String name,
        String description,
        String ownerId,
        String ownerName,
        String status,
        String strategyType,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        List<AdminStrategyCategoryRef> categories,
        CurrentVersion currentVersion) {

    public AdminStrategyDetail {
        categories = categories == null ? List.of() : List.copyOf(categories);
    }

    /** 当前生效版本。 */
    public record CurrentVersion(String id, int versionNo, String code, Map<String, Object> parameters,
                                 String codeHash, OffsetDateTime createdAt) { }
}
