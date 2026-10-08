package com.helix.quant.auth;

/**
 * 隐私导出数据源端口：按用户聚合可导出的个人数据。
 * currentSessionId 用于在会话列表中标记「当前会话」，属展示口径而非过滤条件。
 */
public interface PrivacyExportDataSource {
    /** 加载指定用户的可导出数据；currentSessionId 仅用于标记当前会话。 */
    PrivacyExportData load(String userId, String currentSessionId);
}
