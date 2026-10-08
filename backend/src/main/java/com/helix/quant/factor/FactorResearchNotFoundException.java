package com.helix.quant.factor;

/** 因子研究资源（因子/版本/运行）不存在或对当前用户不可见时抛出，由异常处理器映射为 404。 */
public class FactorResearchNotFoundException extends RuntimeException {
    public FactorResearchNotFoundException(String id) { super("因子研究资源不存在: " + id); }
}
