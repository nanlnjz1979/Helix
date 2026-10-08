package com.helix.quant.admin;

/** 数据集版本不存在，映射为 HTTP 404。 */
public class AdminDatasetNotFoundException extends RuntimeException {
    public AdminDatasetNotFoundException(String message) {
        super(message);
    }
}
