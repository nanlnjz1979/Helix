package com.helix.quant.admin.policy;

/** 指定的策略版本不存在，映射为 HTTP 404。 */
public class AdminPolicyNotFoundException extends RuntimeException {
    public AdminPolicyNotFoundException(String versionId) {
        super("策略版本不存在：" + versionId);
    }
}
