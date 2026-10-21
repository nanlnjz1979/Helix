package com.helix.quant.auth;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * TOTP 密钥的对称加解密（AES-256-GCM）。
 * 密钥为 Base64 编码的 32 字节；密文格式为 "v1:" + Base64(nonce||ciphertext||tag)，
 * 版本前缀用于将来算法轮换；GCM 同时提供机密性与完整性，解密失败即抛异常（不返回部分明文）。
 */
public class MfaSecretCipher {
    // 密文格式版本前缀，解密时强校验，便于将来算法升级时区分历史密文。
    private static final String VERSION = "v1:";
    // GCM nonce 长度（字节），每次加密随机生成，禁止复用。
    private static final int NONCE_BYTES = 12;
    // GCM 认证标签位数（bit）。
    private static final int TAG_BITS = 128;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    /** 以 Base64 编码的 32 字节密钥构造；密钥缺失、非 Base64 或长度不符时抛 IllegalArgumentException。 */
    public MfaSecretCipher(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalArgumentException(
                    "MFA 加密密钥未配置：请通过 HELIX_AUTH_MFA_ENCRYPTION_KEY 注入 Base64 编码的 32 字节密钥");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(base64Key);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("MFA 加密密钥不是有效的 Base64", exception);
        }
        if (decoded.length != 32) throw new IllegalArgumentException("MFA 加密密钥必须是 32 字节");
        this.key = new SecretKeySpec(decoded, "AES");
    }

    /** 加密明文密钥，返回带版本前缀的密文串。 */
    public String encrypt(String plaintext) {
        if (plaintext == null) throw new IllegalArgumentException("待加密 MFA 密钥不能为空");
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return VERSION + Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + ciphertext.length)
                    .put(nonce).put(ciphertext).array());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("MFA 密钥加密失败", exception);
        }
    }

    /** 解密带版本前缀的密文；版本不符、Base64 非法或完整性校验失败时抛 IllegalArgumentException。 */
    public String decrypt(String ciphertext) {
        if (ciphertext == null || !ciphertext.startsWith(VERSION)) {
            throw new IllegalArgumentException("MFA 密文版本无效");
        }
        byte[] encoded;
        try {
            encoded = Base64.getDecoder().decode(ciphertext.substring(VERSION.length()));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("MFA 密文不是有效的 Base64", exception);
        }
        if (encoded.length <= NONCE_BYTES) throw new IllegalArgumentException("MFA 密文长度无效");
        byte[] nonce = java.util.Arrays.copyOf(encoded, NONCE_BYTES);
        byte[] encrypted = java.util.Arrays.copyOfRange(encoded, NONCE_BYTES, encoded.length);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException exception) {
            throw new IllegalArgumentException("MFA 密文校验失败", exception);
        }
    }
}
