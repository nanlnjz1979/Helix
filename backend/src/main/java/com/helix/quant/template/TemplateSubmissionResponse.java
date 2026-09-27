package com.helix.quant.template;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public record TemplateSubmissionResponse(
        String templateId,
        String templateVersionId,
        String name,
        int versionNo,
        String status,
        BigDecimal publishFeePoints,
        BigDecimal clonePricePoints,
        List<String> tags,
        String rejectionReason,
        OffsetDateTime createdAt) {
}
