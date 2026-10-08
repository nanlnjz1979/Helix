package com.helix.quant.entitlement;

/** 用户有效权益与积分账户的查询入口。 */
public interface EntitlementQueryService {
    /** 返回用户的有效权益（基础策略经覆盖项合并后）；用户无类别时返回空权益。 */
    EntitlementSummary getEntitlements(String userId);

    /** 返回用户积分账户；账户不存在时返回零余额占位。 */
    PointsAccountSummary getPointsAccount(String userId);
}
