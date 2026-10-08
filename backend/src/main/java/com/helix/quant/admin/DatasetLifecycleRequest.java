package com.helix.quant.admin;

/** 生命周期迁移请求体：仅携带操作原因，用于审计。 */
public record DatasetLifecycleRequest(String reason) {
}
