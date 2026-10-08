package com.helix.quant.backtest;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * 产物对象存储配置（前缀 {@code helix.artifact-storage}）。
 *
 * <p>字段含义：{@code enabled} 是否启用对象存储；{@code endpoint} S3 兼容端点；
 * {@code bucket} 存储桶；{@code region} 区域；{@code accessKey}/{@code secretKey}
 * 访问凭据；{@code pathStyle} 是否使用 path-style 寻址（MinIO 等自建服务需要）；
 * {@code timeout} 单次请求超时；{@code maxBytes} 单个产物允许的最大字节数。</p>
 */
@ConfigurationProperties(prefix = "helix.artifact-storage")
public record ArtifactStorageProperties(
        boolean enabled,
        URI endpoint,
        String bucket,
        String region,
        String accessKey,
        String secretKey,
        boolean pathStyle,
        Duration timeout,
        long maxBytes
) {
    /** 启用状态下校验必填项与取值合法性；配置不完整时抛 {@link IllegalStateException}。 */
    public void requireComplete() {
        if (!enabled) return;
        if (endpoint == null || endpoint.toString().isBlank()
                || bucket == null || bucket.isBlank()
                || region == null || region.isBlank()
                || accessKey == null || accessKey.isBlank()
                || secretKey == null || secretKey.isBlank()
                || timeout == null || timeout.isZero() || timeout.isNegative()
                || maxBytes <= 0 || maxBytes > Integer.MAX_VALUE) {
            throw new IllegalStateException("artifact storage configuration is incomplete");
        }
    }
}
