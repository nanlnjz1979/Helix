package com.helix.quant.auth;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

public class MfaSecretCipher {
    private static final String VERSION = "v1:";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public MfaSecretCipher(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalArgumentException("MFA 加密密钥未配置");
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
