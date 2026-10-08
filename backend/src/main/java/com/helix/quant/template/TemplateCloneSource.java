package com.helix.quant.template;

import java.math.BigDecimal;

/**
 * 克隆模板所需的数据来源：目标模板版本及其源码、作者与克隆价格。
 *
 * @param templateVersionId 被克隆的模板版本 ID
 * @param template          模板元信息
 * @param code              模板源码，为空表示源码尚未就绪
 * @param authorId          模板作者，克隆分账的收款方
 * @param clonePricePoints  克隆所需积分，仅正数才发生分账
 */
public record TemplateCloneSource(String templateVersionId, Template template, String code,
                                  String authorId, BigDecimal clonePricePoints) {
}
