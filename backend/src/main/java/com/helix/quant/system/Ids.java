package com.helix.quant.system;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * 统一 ID 生成器。
 *
 * <p>格式：{@code 前缀_yyyyMMddHHmmss_8位大写十六进制}，时间戳为 UTC。
 * 例：{@code sv_20261007153012_AB12CD34}。可读、可按时间排序，便于从 ID 直接看出生成时间。</p>
 *
 * <p>传入的 {@code prefix} 需自带结尾下划线，例如 {@code "sv_"}、{@code "audit_strategy_"}。</p>
 */
public final class Ids {
    // UTC 时间戳格式（yyyyMMddHHmmss），保证 ID 中时间跨时区一致。
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();
    // 随机段长度（位）。
    private static final int RANDOM_LENGTH = 8;
    // 静态共享的 SecureRandom 本身线程安全，可被多线程并发复用。
    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {
    }

    /** 生成 {@code prefix + UTC 时间戳 + 下划线 + 8 位大写十六进制随机}。 */
    public static String generate(String prefix) {
        StringBuilder builder = new StringBuilder(prefix.length() + 1 + 14 + RANDOM_LENGTH);
        builder.append(prefix).append(TIMESTAMP.format(Instant.now())).append('_');
        for (int i = 0; i < RANDOM_LENGTH; i++) {
            builder.append(HEX[RANDOM.nextInt(HEX.length)]);
        }
        return builder.toString();
    }
}
