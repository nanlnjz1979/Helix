package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminEntitlementQualityServiceTest {
    @Test
    void marksTheDependencyConstructorForSpringInjection() throws Exception {
        assertNotNull(AdminEntitlementQualityService.class
                .getConstructor(AdminEntitlementQualityRepository.class)
                .getAnnotation(Autowired.class));
    }

    @Test
    void derivesQualityIssuesFromCategoryAndAssignmentAggregates() {
        AdminEntitlementQualityRepository repository = mock(AdminEntitlementQualityRepository.class);
        when(repository.load()).thenReturn(new AdminEntitlementQualityRepository.Aggregates(
                4, 2, 1, 1, 20, 3, 2, 5, 1));

        AdminEntitlementQuality result = new AdminEntitlementQualityService(repository)
                .get(OffsetDateTime.parse("2026-08-14T07:00:00Z"));

        assertEquals(4, result.categories().active());
        assertEquals(20, result.assignments().active());
        assertEquals(5, result.issues().size());
        assertEquals("ACTIVE_CATEGORY_WITHOUT_POLICY", result.issues().get(0).code());
    }

    @Test
    void returnsNoIssuesForConsistentEntitlementData() {
        AdminEntitlementQualityRepository repository = mock(AdminEntitlementQualityRepository.class);
        when(repository.load()).thenReturn(new AdminEntitlementQualityRepository.Aggregates(
                4, 0, 0, 0, 20, 0, 0, 0, 0));

        AdminEntitlementQuality result = new AdminEntitlementQualityService(repository)
                .get(OffsetDateTime.parse("2026-08-14T07:00:00Z"));

        assertEquals(0, result.issues().size());
    }
}
