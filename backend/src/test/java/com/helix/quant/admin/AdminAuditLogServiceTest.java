package com.helix.quant.admin;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminAuditLogServiceTest {
    @Test
    void clampsLimitAndNormalizesBlankFilters() {
        AdminAuditLogRepository repository = mock(AdminAuditLogRepository.class);
        when(repository.find(100, null, null)).thenReturn(new AdminAuditLogPage(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"), 0, List.of()));

        AdminAuditLogPage result = new AdminAuditLogService(repository).get(1000, "  ", null);

        assertEquals(0, result.total());
        verify(repository).find(100, null, null);
    }
}
