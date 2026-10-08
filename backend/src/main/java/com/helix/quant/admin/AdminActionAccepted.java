package com.helix.quant.admin;

/** 异步受理结果：仅表示请求已被受理，不代表操作已完成。 */
public record AdminActionAccepted(boolean accepted) {
}
