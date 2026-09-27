package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParameterSchemaValidatorTest {
    @Test
    void validatesNestedArraysEnumsLengthsAndBounds() {
        Map<String, Object> schema = Map.of(
                "type", "object",
                "required", List.of("window", "symbols"),
                "additionalProperties", false,
                "properties", Map.of(
                        "window", Map.of("type", "integer", "minimum", 2, "maximum", 100),
                        "symbols", Map.of("type", "array", "minItems", 1,
                                "items", Map.of("type", "string", "minLength", 2,
                                        "enum", List.of("600000.SH", "000001.SZ"))))
        );

        ParameterSchemaValidator.validate(Map.of("window", 5, "symbols", List.of("600000.SH")), schema);
        assertThatThrownBy(() -> ParameterSchemaValidator.validate(
                Map.of("window", 1, "symbols", List.of("600000.SH")), schema))
                .isInstanceOf(BacktestValidationException.class);
        assertThatThrownBy(() -> ParameterSchemaValidator.validate(
                Map.of("window", 5, "symbols", List.of("BAD")), schema))
                .isInstanceOf(BacktestValidationException.class);
    }

    @Test
    void rejectsAdditionalPropertiesAndSupportsCombinators() {
        Map<String, Object> schema = Map.of(
                "oneOf", List.of(
                        Map.of("type", "object", "required", List.of("mode"),
                                "properties", Map.of("mode", Map.of("const", "fast"))),
                        Map.of("type", "object", "required", List.of("mode", "limit"),
                                "properties", Map.of("mode", Map.of("const", "safe"),
                                        "limit", Map.of("type", "number", "exclusiveMinimum", 0)))));

        ParameterSchemaValidator.validate(Map.of("mode", "safe", "limit", 1), schema);
        assertThatThrownBy(() -> ParameterSchemaValidator.validate(Map.of("mode", "safe", "extra", true),
                Map.of("type", "object", "additionalProperties", false,
                        "properties", Map.of("mode", Map.of("type", "string")))))
                .isInstanceOf(BacktestValidationException.class);
        assertThatThrownBy(() -> ParameterSchemaValidator.validate(Map.of("mode", "unknown"), schema))
                .isInstanceOf(BacktestValidationException.class);
    }
}
