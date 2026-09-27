package com.helix.quant.backtest;

import java.util.Map;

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
