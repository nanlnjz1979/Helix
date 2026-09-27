package com.helix.quant.template;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record TemplateSubmissionRequest(
        String name,
        String description,
        String typeId,
        List<String> tags,
        String riskLevel,
        String language,
        String sdkType,
        String minimumSdkVersion,
        String code,
        Map<String, Object> parameterSchema,
        BigDecimal clonePricePoints) {
}
