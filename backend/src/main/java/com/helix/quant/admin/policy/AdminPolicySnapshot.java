package com.helix.quant.admin.policy;

import java.util.List;
import java.util.Map;

/**
 * 某个策略的当前值与历史。
 *
 * @param current 当前生效值（camelCase）
 * @param history 历史版本，版本号倒序
 */
public record AdminPolicySnapshot(Map<String, Object> current, List<AdminPolicyVersion> history) {
}
