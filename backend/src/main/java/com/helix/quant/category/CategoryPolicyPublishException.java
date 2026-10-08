package com.helix.quant.category;

/** 类别/策略版本不存在或归属不匹配导致无法发布时抛出，映射为 422。 */
public class CategoryPolicyPublishException extends RuntimeException {
    public CategoryPolicyPublishException(String message) {
        super(message);
    }
}
