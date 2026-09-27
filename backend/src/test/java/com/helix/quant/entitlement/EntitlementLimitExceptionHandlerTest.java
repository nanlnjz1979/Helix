package com.helix.quant.entitlement;

import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EntitlementLimitExceptionHandlerTest {
    @Test
    void returnsUnprocessableEntityForLimitViolation() {
        ResponseEntity<?> response = new AuthorizationExceptionHandler()
                .limitExceeded(new EntitlementLimitExceededException("maxDateRangeDays", 30));

        assertEquals(422, response.getStatusCode().value());
    }
}
