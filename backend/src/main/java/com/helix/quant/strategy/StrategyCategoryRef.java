package com.helix.quant.strategy;

/** 策略所属分类的最小引用（id + 名称）。用户端只读展示用，不返回分类的层级/标签等管理端字段。 */
public record StrategyCategoryRef(String id, String name) {
}
