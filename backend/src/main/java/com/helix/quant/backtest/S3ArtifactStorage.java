package com.helix.quant.backtest;

import org.springframework.http.MediaType;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

/**
 * 基于 S3（或兼容对象存储）的 {@link ArtifactStoragePort} 实现。
 *
 * <p>读取前做多重防御：objectKey/size/sha256 格式校验、对象声明大小与上限（properties.maxBytes）校验、
 * 流式读取限长、SHA-256 摘要比对；任一不满足即返回空（不抛异常），避免读越界或返回脏数据。
 */
public final class S3ArtifactStorage implements ArtifactStoragePort {
    private final S3Client client;
    private final ArtifactStorageProperties properties;

    public S3ArtifactStorage(S3Client client, ArtifactStorageProperties properties) {
        this.client = client;
        this.properties = properties;
        this.properties.requireComplete();
    }

    public static S3Client createClient(ArtifactStorageProperties properties) {
        properties.requireComplete();
        return S3Client.builder()
                .endpointOverride(properties.endpoint())
                .region(Region.of(properties.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(properties.accessKey(), properties.secretKey())))
                .forcePathStyle(properties.pathStyle())
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(properties.timeout())
                        .socketTimeout(properties.timeout()))
                .build();
    }

    @Override
    public Optional<ArtifactContent> read(BacktestArtifact artifact) {
        if (artifact == null || artifact.objectKey() == null || artifact.objectKey().isBlank()
                || artifact.sizeBytes() == null || artifact.sizeBytes() < 0
                || artifact.sizeBytes() > properties.maxBytes()
                || artifact.sha256() == null || !artifact.sha256().matches("sha256:[0-9a-fA-F]{64}")) {
            return Optional.empty();
        }

        GetObjectRequest request = GetObjectRequest.builder()
                .bucket(properties.bucket())
                .key(artifact.objectKey())
                .build();
        try (ResponseInputStream<GetObjectResponse> input = client.getObject(request)) {
            Long contentLength = input.response().contentLength();
            if (contentLength != null && (contentLength < 0 || contentLength > properties.maxBytes()
                    || contentLength != artifact.sizeBytes())) {
                return Optional.empty();
            }

            byte[] bytes = readWithinLimit(input, properties.maxBytes());
            if (bytes == null || bytes.length != artifact.sizeBytes()
                    || !checksumMatches(bytes, artifact.sha256())) {
                return Optional.empty();
            }
            return Optional.of(new ArtifactContent(bytes, contentType(artifact.contentType())));
        } catch (IOException | RuntimeException exception) {
            return Optional.empty();
        }
    }

    @Override
    public void close() {
        client.close();
    }

    private byte[] readWithinLimit(ResponseInputStream<GetObjectResponse> input, long maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) return null;
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private boolean checksumMatches(byte[] bytes, String expected) {
        try {
            byte[] actual = MessageDigest.getInstance("SHA-256").digest(bytes);
            byte[] declared = HexFormat.of().parseHex(expected.substring("sha256:".length()));
            return MessageDigest.isEqual(actual, declared);
        } catch (IllegalArgumentException | NoSuchAlgorithmException exception) {
            return false;
        }
    }

    private MediaType contentType(String declared) {
        if (declared == null || declared.isBlank()) return MediaType.APPLICATION_OCTET_STREAM;
        try {
            return MediaType.parseMediaType(declared);
        } catch (IllegalArgumentException exception) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
