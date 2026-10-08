package com.helix.quant.factor;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 因子定义请求（新建因子或追加版本共用）。
 *
 * @param expression 因子表达式 JSON 语法树，由 {@link FactorExpressionValidator} 校验
 * @param direction  因子方向（ascending/descending）
 * @param category   因子分类，须属于白名单，缺省 other
 */
public record FactorDefinitionRequest(String name, String description, JsonNode expression, String direction, String category) { }
