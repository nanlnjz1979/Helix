package com.helix.quant.entitlement;

import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DatasetAuthorizationExceptionHandlerTest {
    @Test
    void returnsForbiddenWithDatasetAccessErrorCode() {
        ResponseEntity<?> response = new AuthorizationExceptionHandler()
                .datasetAccessDenied(new DatasetAuthorizationDeniedException("cn-stock-daily", "2026-08-11"));

        assertEquals(403, response.getStatusCode().value());
        assertEquals("DATASET_ACCESS_DENIED", ((com.helix.quant.system.ErrorResponse) response.getBody()).code());
    }
}
