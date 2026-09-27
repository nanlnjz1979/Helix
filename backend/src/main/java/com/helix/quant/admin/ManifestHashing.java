package com.helix.quant.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HexFormat;

/** 为 Manifest 提供与 Worker 一致的、去除自身 hash 字段的规范化摘要。 */
public final class ManifestHashing {
    private ManifestHashing() {
    }

    public static String sha256(Map<String, Object> manifest, ObjectMapper mapper) {
        if (manifest == null) {
            throw new AdminDatasetValidationException("Manifest JSON 不能为空");
        }
        Map<String, Object> payload = new LinkedHashMap<>(manifest);
        payload.remove("manifestHash");
        ObjectMapper canonicalMapper = mapper.copy()
                .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        try {
            byte[] canonical = canonicalMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new AdminDatasetValidationException("Manifest JSON 无法规范化");
        }
    }
}
