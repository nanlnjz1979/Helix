package com.helix.quant.backup;

/** 已有备份操作正在执行，本次请求被拒绝（映射为 HTTP 409）。 */
public class BackupOperationInProgressException extends RuntimeException {
    public BackupOperationInProgressException(String message) {
        super(message);
    }
}
