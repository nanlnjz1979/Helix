package com.helix.quant.backtest;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 产物对象存储的 Spring 装配。
 *
 * <p>按 {@link ArtifactStorageProperties#enabled} 选择实现：关闭时注入
 * {@link UnavailableArtifactStorage}（读取一律返回空），开启时注入基于 S3 的
 * {@link S3ArtifactStorage}。Bean 以 {@code destroyMethod = "close"} 注册，
 * 容器关闭时会释放底层 S3 客户端连接资源。</p>
 */
@Configuration
@EnableConfigurationProperties(ArtifactStorageProperties.class)
public class ArtifactStorageConfiguration {
    /** 装配产物存储端口；未启用时返回不可用占位实现。 */
    @Bean(destroyMethod = "close")
    public ArtifactStoragePort artifactStorage(ArtifactStorageProperties properties) {
        if (!properties.enabled()) return new UnavailableArtifactStorage();
        return new S3ArtifactStorage(S3ArtifactStorage.createClient(properties), properties);
    }
}
