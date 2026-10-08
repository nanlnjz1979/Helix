package com.helix.quant.admin;

/**
 * 用户列表查询条件。
 *
 * @param q        模糊匹配 email/id（大小写不敏感）
 * @param status   精确匹配用户状态
 * @param role     精确匹配人员类别 code
 * @param mfa      {@code enabled} 表示仅启用 MFA；其它非空值表示仅未启用
 * @param cursor   游标分页键（{@code base64url(created_at|id)}），null 表示首页
 * @param pageSize 每页条数
 */
public record AdminUserQuery(
        String q,
        String status,
        String role,
        String mfa,
        String cursor,
        int pageSize) {
}
