package com.helix.quant.category;

import java.util.List;

/** 策略分类的写操作请求体。字段校验在 {@link StrategyCategoryService}，不在这里。 */
public final class StrategyCategoryRequests {

    private StrategyCategoryRequests() {
    }

    /**
     * 创建/更新共用同一组字段（更新是整体替换，不做局部 patch，语义更简单）。
     *
     * @param parentId 父类别 id；null 表示根级
     * @param visibility {@code public} / {@code private}；为空时按 public 处理
     * @param sortOrder 同级排序，越小越靠前；为空按 0
     * @param tags 标签；为空表示清空
     */
    public record Upsert(
            String name,
            String description,
            String parentId,
            String visibility,
            Integer sortOrder,
            List<String> tags) {

        public Upsert {
            tags = tags == null ? List.of() : List.copyOf(tags);
        }
    }

    /** 批量把策略归入某类别；已归入的会被忽略（幂等）。 */
    public record AssignStrategies(List<String> strategyIds) {

        public AssignStrategies {
            strategyIds = strategyIds == null ? List.of() : List.copyOf(strategyIds);
        }
    }
}
