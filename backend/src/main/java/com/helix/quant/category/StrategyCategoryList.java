package com.helix.quant.category;

import java.util.List;

/**
 * 策略分类列表页需要的一屏数据：类别列表 + 标签全集。
 *
 * <p>标签全集放在这里而不是统计接口：列表页要同时用到两者，放一起前端一次请求就能渲染筛选面板。
 * 树结构不单独出接口——前端拿扁平的 {@code parentId} 自己拼，省一个端点也省一次往返。</p>
 */
public record StrategyCategoryList(List<StrategyCategory> items, List<String> tags) {

    public StrategyCategoryList {
        items = items == null ? List.of() : List.copyOf(items);
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
