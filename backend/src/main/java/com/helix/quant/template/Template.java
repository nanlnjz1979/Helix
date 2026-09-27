package com.helix.quant.template;

import java.util.Map;

public record Template(
        String id,
        String name,
        String version,
        String status,
        String riskLevel,
        String language,
        String sdkType,
        String minimumSdkVersion,
        String codeHash,
        Map<String, Object> parameterSchema) {
}
