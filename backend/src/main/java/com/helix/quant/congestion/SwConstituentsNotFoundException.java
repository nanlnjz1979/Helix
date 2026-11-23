package com.helix.quant.congestion;

/** 请求的行业不存在，或所选日期没有可用行情。 */
public class SwConstituentsNotFoundException extends RuntimeException {
    public SwConstituentsNotFoundException(String message) {
        super(message);
    }
}
