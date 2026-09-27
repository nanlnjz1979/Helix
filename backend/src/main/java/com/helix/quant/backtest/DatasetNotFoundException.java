package com.helix.quant.backtest;

public class DatasetNotFoundException extends RuntimeException {
    public DatasetNotFoundException(String identifier) {
        super("数据集版本不存在: " + identifier);
    }
}
