package com.helix.quant.category;

/** 策略分类入参非法（名称空、父级成环、可见性取值非法等），映射为 HTTP 422。 */
public class StrategyCategoryValidationException extends RuntimeException {
    public StrategyCategoryValidationException(String message) {
        super(message);
    }
}
