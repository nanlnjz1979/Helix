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

/**
 * 为 Manifest 提供与 Worker 一致的、去除自身 hash 字段的规范化摘要。
 *
 * <p>跨语言契约：Java 端与 Worker 端必须产出逐字节一致的 hash，任一步骤偏差都会导致
 * 登记校验失败。固定步骤为：
 * <ol>
 *   <li>移除顶层 {@code manifestHash} 字段（hash 不覆盖自身，故不能先写 hash 再重算）；</li>
 *   <li>递归按键名排序（对象属性与 Map entry 均按 key 升序）；</li>
 *   <li>序列化为无多余空白的紧凑 JSON；</li>
 *   <li>以 UTF-8 编码后计算 SHA-256；</li>
 *   <li>输出形如 {@code sha256:{64 位小写十六进制}}。</li>
 * </ol>
 *
 * <p>注意：除 {@code manifestHash} 外，{@code generatedAt} 等其余字段全部纳入 hash 覆盖范围，
 * 因此 Manifest 一经生成即不可事后修改（含重新生成时间戳），否则无法通过登记时的重算校验。
 */
public final class ManifestHashing {
    private ManifestHashing() {
    }

    /**
     * 计算 Manifest 的规范化 SHA-256 摘要。
     *
     * @param manifest 原始 Manifest（不可为空）；入参对象不会被修改
     * @param mapper   基础 ObjectMapper，内部会 copy 出开启排序的实例，不改动入参配置
     * @return {@code sha256:{64 位小写十六进制}}
     * @throws AdminDatasetValidationException manifest 为空、无法序列化或运行环境缺少 SHA-256 算法时抛出
     */
    public static String sha256(Map<String, Object> manifest, ObjectMapper mapper) {
        return sha256Excluding(manifest, "manifestHash", mapper);
    }

    /**
     * 对 Manifest 内的嵌套结构计算规范化摘要，并移除结构自身的摘要字段。
     *
     * <p>结构目录、对象 DDL 与执行投影复用同一套 canonical JSON 规则，避免 Java
     * 与 Python 对键顺序、空白或数字格式产生不同结果。</p>
     */
    public static String sha256Excluding(Map<String, Object> payload, String excludedField,
                                         ObjectMapper mapper) {
        if (payload == null) {
            throw new AdminDatasetValidationException("待摘要 JSON 不能为空");
        }
        Map<String, Object> canonicalPayload = new LinkedHashMap<>(payload);
        if (excludedField != null) canonicalPayload.remove(excludedField);
        ObjectMapper canonicalMapper = mapper.copy()
                .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        try {
            byte[] canonical = canonicalMapper.writeValueAsString(canonicalPayload).getBytes(StandardCharsets.UTF_8);
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new AdminDatasetValidationException("JSON 无法规范化");
        }
    }
}
