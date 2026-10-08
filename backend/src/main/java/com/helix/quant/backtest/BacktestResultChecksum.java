package com.helix.quant.backtest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.Comparator;

/**
 * 回测结果校验和（包内工具，不可实例化）。
 *
 * <p>按固定字段顺序构造规范 Map 后计算 SHA-256，并与 Python 侧对齐：时间用 {@code Instant}
 * 的 ISO-8601（0/3/6/9 位小数）；对象按键排序；整数转字符串；浮点归一化（含把 -0.0 折叠为
 * 0.0）。返回带 {@code sha256:} 前缀的十六进制串。</p>
 */
final class BacktestResultChecksum {
    private BacktestResultChecksum() { }

    /** 计算结果的规范化 SHA-256；序列化或算法不可用时抛 {@link IllegalStateException}。 */
    static String sha256(ObjectMapper mapper, BacktestResult result) {
        try {
            Map<String, Object> canonical = new LinkedHashMap<>();
            canonical.put("resultId", result.resultId());
            canonical.put("runId", result.runId());
            canonical.put("celeryTaskId", result.celeryTaskId());
            canonical.put("schemaVersion", result.schemaVersion());
            canonical.put("status", result.status());
            // Instant keeps ISO-8601 fractional seconds in 0/3/6/9 digit groups, matching Python.
            canonical.put("generatedAt", result.generatedAt().toInstant().toString());
            canonical.put("summary", result.summary());
            canonical.put("series", result.series());
            canonical.put("warnings", result.warnings());
            canonical.put("artifacts", result.artifacts());
            canonical.put("runtime", result.runtime());
            JsonNode normalized = normalize(mapper.valueToTree(canonical));
            byte[] bytes = mapper.writeValueAsBytes(normalized);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return "sha256:" + java.util.HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("回测结果 checksum 无法计算", exception);
        }
    }

    private static JsonNode normalize(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = JsonNodeFactory.instance.objectNode();
            var fields = new ArrayList<Map.Entry<String, JsonNode>>();
            node.fields().forEachRemaining(fields::add);
            fields.sort(Comparator.comparing(Map.Entry::getKey));
            fields.forEach(entry -> sorted.set(entry.getKey(), normalize(entry.getValue())));
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode array = (ArrayNode) node;
            for (int i = 0; i < array.size(); i++) array.set(i, normalize(array.get(i)));
        }
        if (node.isIntegralNumber()) {
            return TextNode.valueOf(node.bigIntegerValue().toString());
        }
        if (node.isFloatingPointNumber()) {
            // Collapse signed zero so "-0.0" matches Python and BigDecimal plain form.
            if (node.doubleValue() == 0.0) {
                return TextNode.valueOf("0.0");
            }
            String rendered = node.decimalValue().stripTrailingZeros().toPlainString();
            if (!rendered.contains(".")) rendered += ".0";
            return TextNode.valueOf(rendered);
        }
        return node;
    }
}
