package com.helix.quant.auth;

/**
 * 更新当前用户展示资料的请求体。
 *
 * <p>三项均为可选：留空（null 或空白）表示清空该字段。邮箱不在本接口修改——它是登录标识，
 * 变更需要走邮箱验证流程。</p>
 */
public record UpdateProfileRequest(String username, String fullName, String phone) {
}
