package com.helix.quant.entitlement;

/** 新用户默认权益开通边界（实现须保证幂等）。 */
public interface DefaultEntitlementProvisioner {
    /** 为指定用户补齐默认人员类别与积分账户；重复调用不得产生副作用。 */
    void provision(String userId);
}
