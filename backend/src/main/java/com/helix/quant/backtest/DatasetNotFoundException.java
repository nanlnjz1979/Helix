package com.helix.quant.backtest;

/** 数据集版本不存在（按 id:version 等标识定位失败）。 */
public class DatasetNotFoundException extends RuntimeException {
    public DatasetNotFoundException(String identifier) {
        super("数据集版本不存在: " + identifier);
    }
}
