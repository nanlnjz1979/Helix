package com.helix.quant.admin.policy;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 备份策略的保存请求。
 *
 * <p>字段用包装类型而非 {@code int}：缺失时留 null 交给服务层报「不能为空」，
 * 否则 Jackson 会先把缺字段静默填成 0，错误信息就变成了「必须大于 0」，看不出真正原因。</p>
 */
public record AdminBackupPolicyRequest(
        Integer rpoMinutes,
        Integer rtoMinutes,
        Integer retentionDays,
        String ownerTeam,
        String ownerContact,
        String reason) {

    /** 转成策略值 map（不含 reason）。 */
    public Map<String, Object> toPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rpoMinutes", rpoMinutes);
        payload.put("rtoMinutes", rtoMinutes);
        payload.put("retentionDays", retentionDays);
        payload.put("ownerTeam", ownerTeam);
        payload.put("ownerContact", ownerContact);
        return payload;
    }
}
