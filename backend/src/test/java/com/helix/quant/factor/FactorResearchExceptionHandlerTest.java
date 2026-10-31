package com.helix.quant.factor;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FactorResearchExceptionHandlerTest {
    @Test
    void mapsCatalogOnlyDatasetToTypedCapabilityError() {
        ResponseEntity<Map<String, String>> response = new FactorResearchExceptionHandler()
                .datasetCapabilityUnsupported(new DatasetCapabilityUnsupportedException(
                        "要求 backtestDailyExecution=true"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody())
                .containsEntry("code", "DATASET_CAPABILITY_UNSUPPORTED")
                .containsEntry("message", "要求 backtestDailyExecution=true");
    }
}
