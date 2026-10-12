package com.helix.quant.strategy;

import java.util.List;
import java.util.Map;

/**
 * 更新策略请求体。语义为"全量覆盖"：更新会追加一个新版本，
 * 字段校验规则与创建一致（见 {@link StrategyService}）。
 *
 * @param categoryIds 策略分类 ID 列表；为 {@code null} 表示不改动分类归属，为空数组表示清空
 */
public record UpdateStrategyRequest(
        String name,
        String description,
        String strategyType,
        String code,
        Map<String, Object> parameters,
        List<String> categoryIds) {

    /** 兼容构造：不带分类。 */
    public UpdateStrategyRequest(String name, String description, String strategyType, String code,
                                 Map<String, Object> parameters) {
        this(name, description, strategyType, code, parameters, null);
    }
}
