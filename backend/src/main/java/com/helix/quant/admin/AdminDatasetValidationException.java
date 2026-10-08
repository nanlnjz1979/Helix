package com.helix.quant.admin;

/** 数据集请求校验失败（字段非法、Manifest 契约不满足等），映射为 HTTP 422。 */
public class AdminDatasetValidationException extends RuntimeException {
    public AdminDatasetValidationException(String message) {
        super(message);
    }
}
