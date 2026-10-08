package com.helix.quant.entitlement;

/** 模板积分操作（发布费冻结/结算/退款、克隆分账）校验失败时抛出。 */
public class TemplatePointsException extends RuntimeException {
    public TemplatePointsException(String message) {
        super(message);
    }
}
