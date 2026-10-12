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
        when(repository.find(100, 0, null, null, null, null)).thenReturn(new AdminAuditLogPage(
                OffsetDateTime.parse("2026-08-14T07:00:00Z"), 0, List.of()));

        AdminAuditLogPage result = new AdminAuditLogService(repository).get(1000, null, "  ", null, null, null);

        assertEquals(0, result.total());
        verify(repository).find(100, 0, null, null, null, null);
    }

    @Test
    void clampsNegativeOffsetAndSwapsReversedTimeRange() {
        AdminAuditLogRepository repository = mock(AdminAuditLogRepository.class);
        OffsetDateTime later = OffsetDateTime.parse("2026-08-14T00:00:00Z");
        OffsetDateTime earlier = OffsetDateTime.parse("2026-08-01T00:00:00Z");
        when(repository.find(50, 0, null, null, earlier, later)).thenReturn(new AdminAuditLogPage(later, 0, List.of()));

        // 传反的区间（from 晚于 to）应被交换，而不是返回空结果
        new AdminAuditLogService(repository).get(null, -5, null, null, later, earlier);

        verify(repository).find(50, 0, null, null, earlier, later);
    }
}
