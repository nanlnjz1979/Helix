package com.helix.quant.auth;

/**
 * 隐私导出下载结果：导出记录 ID 与其快照 JSON 原文。
 * payloadJson 为用户个人数据快照，仅在归属校验通过后返回，禁止对外缓存或落日志。
 */
public record PrivacyExportDownload(String exportId, String payloadJson) {
}
