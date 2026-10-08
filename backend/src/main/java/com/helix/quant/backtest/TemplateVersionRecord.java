package com.helix.quant.backtest;

import java.util.Map;

/**
 * 模板版本记录。status 须为 published；language/sdkType 限定为 python/qwesdk；
 * minimumSdkVersion 为最低 SDK 版本要求；riskLevel 为风险等级；codeHash 为模板源码摘要。
 */
public record TemplateVersionRecord(
        String id,
        String templateId,
        int versionNo,
        String status,
        String language,
        String sdkType,
        String minimumSdkVersion,
        String riskLevel,
        String codeHash,
        Map<String, Object> parameterSchema) {
}
