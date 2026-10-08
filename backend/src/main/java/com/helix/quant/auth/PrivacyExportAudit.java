package com.helix.quant.auth;

/**
 * 隐私导出审计端口：每次发起导出时记录「谁、哪个导出、什么范围」。
 * 实现通常在导出事务内同步写入审计表；审计失败会随事务一起回滚。
 */
public interface PrivacyExportAudit {
    /** 记录一次导出请求；scope 为导出数据范围标识。 */
    void requested(String userId, String exportId, String scope);
}
