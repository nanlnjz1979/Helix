package com.helix.quant.admin.policy;

import java.util.LinkedHashMap;
import java.util.Map;

/** 产物生命周期策略的保存请求；字段用包装类型的原因同 {@link AdminBackupPolicyRequest}。 */
public record AdminLifecyclePolicyRequest(
        Integer resultRetentionDays,
        Integer logRetentionDays,
        Integer reportRetentionDays,
        Integer tempRetentionHours,
        String ownerTeam,
        String ownerContact,
        String reason) {

    /** 转成策略值 map（不含 reason）。 */
    public Map<String, Object> toPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("resultRetentionDays", resultRetentionDays);
        payload.put("logRetentionDays", logRetentionDays);
        payload.put("reportRetentionDays", reportRetentionDays);
        payload.put("tempRetentionHours", tempRetentionHours);
        payload.put("ownerTeam", ownerTeam);
        payload.put("ownerContact", ownerContact);
        return payload;
    }
}
