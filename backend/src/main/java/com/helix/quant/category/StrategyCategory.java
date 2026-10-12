package com.helix.quant.category;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 策略分类（管理端维护的分类体系）。
 *
 * <p>层级用 {@code parentId} 自引用表达，深度不限；根级类别的 {@code parentId} 为 null。
 * {@code strategyCount} 是该类别<b>直接</b>关联的策略数，不含子类别的策略——父类的数量要看整棵子树时由前端累加，
 * 免得后端把「直接」和「含子级」两种口径混在一个字段里。</p>
 *
 * @param parentName 父类别名（冗余出来省一次前端查表；无父级时为 null）
 * @param visibility {@code public} / {@code private}；目前没有面向普通用户的分类浏览入口，暂无消费方
 * @param tags 标签，按字母序
 */
public record StrategyCategory(
        String id,
        String name,
        String description,
        String parentId,
        String parentName,
        String visibility,
        int sortOrder,
        List<String> tags,
        long strategyCount,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public StrategyCategory {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
