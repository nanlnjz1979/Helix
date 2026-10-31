package com.helix.quant.factor;

/** 数据集已登记，但其能力不能用于当前因子研究运行。 */
public class DatasetCapabilityUnsupportedException extends RuntimeException {
    public DatasetCapabilityUnsupportedException(String message) {
        super(message);
    }
}
