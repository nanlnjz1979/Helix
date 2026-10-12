package com.helix.quant.category;

/** 目标策略分类不存在，映射为 HTTP 404。 */
public class StrategyCategoryNotFoundException extends RuntimeException {
    public StrategyCategoryNotFoundException(String categoryId) {
        super("策略分类不存在：" + categoryId);
    }
}
