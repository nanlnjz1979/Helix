package com.helix.quant.backtest;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 轻量 JSON Schema 校验器（包内可见），仅覆盖回测参数常用的关键字子集：
 * type/const/enum/oneOf/anyOf、string 的 minLength/maxLength、number 的
 * minimum/exclusiveMinimum/maximum/exclusiveMaximum、array 的 minItems/maxItems/items、
 * object 的 required/properties/additionalProperties。校验失败统一抛
 * {@link BacktestValidationException}（消息前缀 "parameters"）。
 */
final class ParameterSchemaValidator {
    private ParameterSchemaValidator() { }

    static void validate(Map<String, Object> parameters, Map<String, Object> schema) {
        if (schema == null || schema.isEmpty()) return;
        validateValue(parameters, schema, "$");
    }

    private static void validateValue(Object value, Map<String, Object> schema, String path) {
        if (schema.get("oneOf") instanceof Collection<?> options && !options.isEmpty()) {
            boolean matches = options.stream().filter(Map.class::isInstance).anyMatch(option -> {
                try { validateValue(value, cast(option), path); return true; }
                catch (BacktestValidationException ignored) { return false; }
            });
            if (!matches) throw invalid(path + " 不满足 oneOf");
            return;
        }
        if (schema.get("anyOf") instanceof Collection<?> options && !options.isEmpty()) {
            boolean matches = options.stream().filter(Map.class::isInstance).anyMatch(option -> {
                try { validateValue(value, cast(option), path); return true; }
                catch (BacktestValidationException ignored) { return false; }
            });
            if (!matches) throw invalid(path + " 不满足 anyOf");
        }
        String type = schema.get("type") instanceof String s ? s : null;
        if (type != null && !matches(value, type)) throw invalid(path + " 类型必须为 " + type);
        if (schema.containsKey("const") && !java.util.Objects.equals(value, schema.get("const"))) {
            throw invalid(path + " 必须为 " + schema.get("const"));
        }
        if (schema.get("enum") instanceof Collection<?> allowed && !allowed.contains(value)) {
            throw invalid(path + " 不是允许的值");
        }
        if (value instanceof Map<?, ?> map) validateObject(map, schema, path);
        if (value instanceof Collection<?> collection) validateArray(collection, schema, path);
        if (value instanceof String string) {
            checkNumber(schema, "minLength", string.length(), path);
            checkNumber(schema, "maxLength", string.length(), path, false);
        }
        if (value instanceof Number number) {
            BigDecimal decimal = new BigDecimal(number.toString());
            checkDecimal(schema, "minimum", decimal, path, false);
            checkDecimal(schema, "exclusiveMinimum", decimal, path, true);
            checkDecimal(schema, "maximum", decimal, path, false);
            checkDecimal(schema, "exclusiveMaximum", decimal, path, true);
        }
    }

    private static void validateObject(Map<?, ?> map, Map<String, Object> schema, String path) {
        if (schema.get("required") instanceof Collection<?> required) {
            for (Object field : required) if (field instanceof String name && !map.containsKey(name)) {
                throw invalid(path + "." + name + " 不能为空");
            }
        } else if (schema.get("required") instanceof Object[] required) {
            for (Object field : required) if (field instanceof String name && !map.containsKey(name)) {
                throw invalid(path + "." + name + " 不能为空");
            }
        }
        Map<?, ?> properties = schema.get("properties") instanceof Map<?, ?> p ? p : Map.of();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String name)) continue;
            Object childSchema = properties.get(name);
            if (childSchema instanceof Map<?, ?> child) validateValue(entry.getValue(), cast(child), path + "." + name);
            else if (Boolean.FALSE.equals(schema.get("additionalProperties"))) throw invalid(path + "." + name + " 不是允许的参数");
        }
    }

    private static void validateArray(Collection<?> values, Map<String, Object> schema, String path) {
        checkNumber(schema, "minItems", values.size(), path);
        checkNumber(schema, "maxItems", values.size(), path, false);
        if (schema.get("items") instanceof Map<?, ?> itemSchema) {
            int index = 0;
            for (Object value : values) validateValue(value, cast(itemSchema), path + "[" + index++ + "]");
        }
    }

    private static boolean matches(Object value, String type) {
        return switch (type) {
            case "object" -> value instanceof Map<?, ?>;
            case "array" -> value instanceof Collection<?>;
            case "string" -> value instanceof String;
            case "integer" -> value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long;
            case "number" -> value instanceof Number;
            case "boolean" -> value instanceof Boolean;
            case "null" -> value == null;
            default -> true;
        };
    }

    private static void checkNumber(Map<String, Object> schema, String key, int actual, String path) {
        checkNumber(schema, key, actual, path, true);
    }

    private static void checkNumber(Map<String, Object> schema, String key, int actual, String path, boolean min) {
        if (schema.get(key) instanceof Number expected) {
            int value = expected.intValue();
            if ((min && actual < value) || (!min && actual > value)) throw invalid(path + " " + key + " 不满足约束");
        }
    }

    private static void checkDecimal(Map<String, Object> schema, String key, BigDecimal actual, String path, boolean exclusive) {
        if (schema.get(key) instanceof Number expected) {
            int comparison = actual.compareTo(new BigDecimal(expected.toString()));
            if ((key.startsWith("minimum") && comparison < (exclusive ? 1 : 0))
                    || (key.startsWith("maximum") && comparison > (exclusive ? -1 : 0))) {
                throw invalid(path + " " + key + " 不满足约束");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Object value) { return (Map<String, Object>) value; }

    private static BacktestValidationException invalid(String message) {
        return new BacktestValidationException("parameters " + message);
    }
}
