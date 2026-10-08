package com.helix.quant.admin;

/** 备份状态数据加载失败（底层数据访问异常），映射为 HTTP 500。 */
public class AdminBackupOverviewUnavailableException extends RuntimeException {
    public AdminBackupOverviewUnavailableException(Throwable cause) {
        super("备份状态暂时不可用", cause);
    }
}
