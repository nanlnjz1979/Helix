package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.Map;

/**
 * 事件 payload 的规范化 SHA-256 校验和（包内工具，不可实例化）。
 *
 * <p>先对 JSON 对象按键排序、递归规范化（数组保持顺序），再序列化计算摘要，保证与跨语言
 * 实现（如 Python 侧）对同一 payload 得到一致结果。返回带 {@code sha256:} 前缀的十六进制串。</p>
 */
final class BacktestEventPayloadChecksum {
    private BacktestEventPayloadChecksum() { }

    /** 计算 payload 的规范化 SHA-256；序列化或算法不可用时抛 {@link IllegalStateException}。 */
    static String sha256(ObjectMapper mapper, Map<String, Object> payload) {
        try {
            JsonNode canonical = canonical(mapper.valueToTree(payload));
            byte[] bytes = mapper.writeValueAsBytes(canonical);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder("sha256:");
            for (byte value : digest) hex.append(String.format("%02x", value));
            return hex.toString();
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("事件 payload 无法计算 checksum", exception);
        }
    }

    private static JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = JsonNodeFactory.instance.objectNode();
            var fields = new ArrayList<Map.Entry<String, JsonNode>>();
            node.fields().forEachRemaining(fields::add);
            fields.sort(Comparator.comparing(Map.Entry::getKey));
            fields.forEach(entry -> sorted.set(entry.getKey(), canonical(entry.getValue())));
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode array = (ArrayNode) node;
            for (int i = 0; i < array.size(); i++) array.set(i, canonical(array.get(i)));
        }
        return node;
    }
}
