package com.helix.quant.factor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * 因子表达式校验与规范化。
 *
 * <p>表达式是一棵受限 JSON 语法树，仅允许白名单内的运算符（{@link #UNARY}/{@link #BINARY}/
 * {@link #WINDOW} + {@code literal}/{@code field}）、白名单行情字段（{@link #FIELDS}），
 * 深度上限 16、窗口范围 1~252。校验同时把节点字段名排序生成规范化 JSON，并据此计算
 * {@code contentHash}——它是跨仓库契约中因子身份的一部分，须在 Helix 与 QWeSDK 两侧保持一致。</p>
 */
@Component
public class FactorExpressionValidator {
    private static final List<String> CONTRACT_RESOURCES = List.of(
            "contracts/factor_research_v1_2.json",
            "contracts/factor_research_v1_1.json");

    // 允许引用的字段白名单。字段集合以跨仓库契约为唯一来源 —— Helix 与
    // QWeSDK 各自维护一份白名单必然漂移，届时同一份因子在一边能保存、
    // 另一边算不出来。优先读取当前 1.2.0，并兼容尚未升级的部署包。
    private static final Set<String> FIELDS = loadFieldWhitelist();

    /** 从随包发布的契约里取 expression 的字段枚举，缺失时逐级回退。 */
    private static Set<String> loadFieldWhitelist() {
        Set<String> fallback = Set.of(
                "open", "high", "low", "close", "volume", "amount", "turnover", "returns");
        for (String contractResource : CONTRACT_RESOURCES) {
            ClassPathResource resource = new ClassPathResource(contractResource);
            if (!resource.exists()) continue;
            try (InputStream stream = resource.getInputStream()) {
                JsonNode schema = new ObjectMapper().readTree(stream);
                Set<String> fields = new LinkedHashSet<>(fallback);
                for (JsonNode node : schema.path("$defs").path("expression").path("oneOf")) {
                    JsonNode names = node.path("properties").path("name").path("enum");
                    if (names.isArray()) {
                        names.forEach(item -> fields.add(item.asText()));
                    }
                }
                return Set.copyOf(fields);
            } catch (IOException | RuntimeException ignored) {
                // 当前版本损坏时继续尝试上一版；最终回退到基础行情字段。
            }
        }
        return fallback;
    }
    // 单目运算符：positive/negative 取符号，rank/zscore 为横截面标准化。
    private static final Set<String> UNARY = Set.of("positive", "negative", "rank", "zscore");
    // 二元算术运算符。
    private static final Set<String> BINARY = Set.of("add", "sub", "mul", "div");
    // 带 window 参数的时序运算符（窗口按交易日计）。
    private static final Set<String> WINDOW = Set.of("lag", "rolling_mean", "rolling_std");
    private final ObjectMapper mapper;

    public FactorExpressionValidator(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** 校验并规范化表达式；返回规范化后的语法树、去重排序的依赖字段集与内容哈希。 */
    public Result validate(JsonNode expression) {
        TreeSet<String> dependencies = new TreeSet<>();
        JsonNode normalized = validateNode(expression, 1, dependencies);
        return new Result(normalized, Set.copyOf(dependencies), "sha256:" + sha256(canonical(normalized)));
    }

    // 递归校验单个节点：深度/字段/取值合法性，同时收集依赖字段并输出规范化节点。
    private JsonNode validateNode(JsonNode node, int depth, Set<String> dependencies) {
        if (depth > 16 || node == null || !node.isObject()) throw new IllegalArgumentException("因子表达式结构或深度不合法");
        String op = text(node, "op");
        ObjectNode normalized = mapper.createObjectNode();
        normalized.put("op", op);
        switch (op) {
            case "literal" -> {
                requireFields(node, "op", "value");
                JsonNode value = node.get("value");
                if (value == null || !value.isNumber() || !Double.isFinite(value.doubleValue())) {
                    throw new IllegalArgumentException("因子常量必须是有限数值");
                }
                normalized.put("value", value.decimalValue());
            }
            case "field" -> {
                requireFields(node, "op", "name");
                String field = text(node, "name");
                if (!FIELDS.contains(field)) throw new IllegalArgumentException("因子字段不在契约白名单中");
                dependencies.add(field);
                normalized.put("name", field);
            }
            case "positive", "negative", "rank", "zscore" -> {
                requireFields(node, "op", "value");
                normalized.set("value", validateNode(node.get("value"), depth + 1, dependencies));
            }
            case "lag", "rolling_mean", "rolling_std" -> {
                requireFields(node, "op", "value", "window");
                JsonNode window = node.get("window");
                if (window == null || !window.isIntegralNumber() || window.intValue() < 1 || window.intValue() > 252) {
                    throw new IllegalArgumentException("因子窗口必须介于 1 到 252");
                }
                normalized.put("window", window.intValue());
                normalized.set("value", validateNode(node.get("value"), depth + 1, dependencies));
            }
            case "add", "sub", "mul", "div" -> {
                requireFields(node, "op", "left", "right");
                normalized.set("left", validateNode(node.get("left"), depth + 1, dependencies));
                normalized.set("right", validateNode(node.get("right"), depth + 1, dependencies));
            }
            default -> throw new IllegalArgumentException("因子表达式运算符不受支持");
        }
        return normalized;
    }

    // 节点字段必须与预期集合完全一致（既不允许缺失，也不允许多余字段）。
    private static void requireFields(JsonNode node, String... expected) {
        Set<String> allowed = Set.of(expected);
        var names = node.fieldNames();
        TreeSet<String> actual = new TreeSet<>();
        while (names.hasNext()) actual.add(names.next());
        if (!actual.equals(new TreeSet<>(allowed))) throw new IllegalArgumentException("因子表达式节点字段不合法");
    }

    private static String text(JsonNode node, String key) {
        JsonNode value = node.get(key);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalArgumentException("因子表达式节点缺少 " + key);
        }
        return value.textValue();
    }

    // 生成规范化 JSON：对象键按字典序排列，保证相同表达式得到稳定、跨语言一致的字符串与哈希。
    private String canonical(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = mapper.createObjectNode();
            TreeSet<String> keys = new TreeSet<>();
            node.fieldNames().forEachRemaining(keys::add);
            keys.forEach(key -> sorted.set(key, canonicalNode(node.get(key))));
            return sorted.toString();
        }
        return node.toString();
    }

    private JsonNode canonicalNode(JsonNode node) {
        if (!node.isObject()) return node.deepCopy();
        ObjectNode sorted = mapper.createObjectNode();
        TreeSet<String> keys = new TreeSet<>();
        node.fieldNames().forEachRemaining(keys::add);
        keys.forEach(key -> sorted.set(key, canonicalNode(node.get(key))));
        return sorted;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("因子表达式摘要生成失败", exception);
        }
    }

    /** 校验结果：规范化表达式、依赖字段集合、内容哈希（{@code sha256:} 前缀）。 */
    public record Result(JsonNode expression, Set<String> dependencies, String contentHash) { }
}
