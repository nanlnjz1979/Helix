package com.helix.quant.template;

import java.math.BigDecimal;

public record TemplateCloneSource(String templateVersionId, Template template, String code,
                                  String authorId, BigDecimal clonePricePoints) {
}
