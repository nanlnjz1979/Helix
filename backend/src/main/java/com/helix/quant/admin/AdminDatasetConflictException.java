package com.helix.quant.admin;

/** 数据集状态冲突（同版本不同 hash、非法迁移、并发变更等），映射为 HTTP 409。 */
public class AdminDatasetConflictException extends RuntimeException {
    public AdminDatasetConflictException(String message) {
        super(message);
    }
}
