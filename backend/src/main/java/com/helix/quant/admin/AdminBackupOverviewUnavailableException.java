package com.helix.quant.admin;

public class AdminBackupOverviewUnavailableException extends RuntimeException {
    public AdminBackupOverviewUnavailableException(Throwable cause) {
        super("备份状态暂时不可用", cause);
    }
}
