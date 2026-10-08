package com.helix.quant.backtest;

import org.springframework.http.MediaType;

/**
 * 回测产物内容载体：原始字节 + 媒体类型。
 *
 * <p>作为 {@link ArtifactStoragePort#read} 的返回值，仅在产物可下载时构造；
 * 两个字段均不可为 null，构造时强校验，不满足即抛 {@link IllegalArgumentException}。</p>
 */
public record ArtifactContent(byte[] bytes, MediaType contentType) {
    public ArtifactContent {
        if (bytes == null || contentType == null) throw new IllegalArgumentException("artifact content is incomplete");
    }
}
