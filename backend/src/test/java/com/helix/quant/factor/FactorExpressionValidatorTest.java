package com.helix.quant.factor;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FactorExpressionValidatorTest {
    private final FactorExpressionValidator validator = new FactorExpressionValidator(new ObjectMapper());

    @Test
    void acceptsOnlyCanonicalMarketDependencies() throws Exception {
        var result = validator.validate(new ObjectMapper().readTree("""
                {"op":"sub","left":{"op":"field","name":"close"},"right":{"op":"literal","value":1}}
                """));

        assertEquals(java.util.Set.of("close"), result.dependencies());
    }

    @Test
    void rejectsUnknownFieldsAndUnsupportedOperations() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> validator.validate(new ObjectMapper().readTree("{\"op\":\"field\",\"name\":\"net_profit\"}")));
        assertThrows(IllegalArgumentException.class,
                () -> validator.validate(new ObjectMapper().readTree("{\"op\":\"python\",\"source\":\"close\"}")));
    }

    @Test
    void acceptsContractFinancialFields() throws Exception {
        var result = validator.validate(new ObjectMapper().readTree(
                "{\"op\":\"field\",\"name\":\"fin_roe_ytd\"}"));

        assertEquals(java.util.Set.of("fin_roe_ytd"), result.dependencies());
    }

    @Test
    void rejectsFinancialFieldsOutsideTheContract() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> validator.validate(new ObjectMapper().readTree(
                        "{\"op\":\"field\",\"name\":\"fin_not_in_contract\"}")));
    }

    @Test
    void rejectsWindowsAboveTheEngineLimit() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> validator.validate(new ObjectMapper().readTree(
                "{\"op\":\"lag\",\"window\":253,\"value\":{\"op\":\"field\",\"name\":\"close\"}}")));
    }
}
