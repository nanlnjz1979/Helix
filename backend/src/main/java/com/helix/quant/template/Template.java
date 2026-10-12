package com.helix.quant.template;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 模板视图对象：模板当前对外可见版本的元信息（不含源码）。
 *
 * @param version           版本号（字符串形式）
 * @param status            对外状态，仅 {@code published} 或 {@code offline}
 * @param codeHash          源码哈希
 * @param parameterSchema   参数 Schema
 * @param templateVersionId 可见版本的主键，管理端据此定位要下线的版本
 * @param createdAt         模板创建时间（取自 templates，与版本无关，列表按它倒序）
 */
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
        Map<String, Object> parameterSchema,
        String templateVersionId,
        OffsetDateTime createdAt) {
}
