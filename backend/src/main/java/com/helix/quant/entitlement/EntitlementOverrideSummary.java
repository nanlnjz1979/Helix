package com.helix.quant.entitlement;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 一条用户级权益覆盖项。
 *
 * @param scope      覆盖作用域标识
 * @param definition 覆盖内容，可含 addPermissions/removePermissions/limits/pricing，
 *                   由 {@link EffectiveEntitlementCalculator} 解释，只能窄幅增删/合并
 * @param startsAt   生效时间
 * @param expiresAt  失效时间；null 表示长期有效
 */
public record EntitlementOverrideSummary(
        String scope,
        Map<String, Object> definition,
        OffsetDateTime startsAt,
        OffsetDateTime expiresAt) {
}
