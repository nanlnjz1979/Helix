package com.helix.quant.category;

/** 策略分类的冲突操作（同级重名、父级不存在、删除仍有子类别的分类），映射为 HTTP 409。 */
public class StrategyCategoryConflictException extends RuntimeException {
    public StrategyCategoryConflictException(String message) {
        super(message);
    }
}
