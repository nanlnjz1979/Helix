package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PointsAdminAdjustmentServiceTest {
    @Test
    void adjustsBatchThroughRepositoryAndReturnsTotals() {
        PointsAdminAdjustmentRepository repository = mock(PointsAdminAdjustmentRepository.class);
        when(repository.findByIdempotency("batch-1")).thenReturn(Optional.empty());
        when(repository.adjust(eq("admin_1"), eq("batch-1"), eq("活动补发"), any()))
                .thenReturn(batch(false));

        PointsAdminAdjustmentBatch result = new PointsAdminAdjustmentService(repository).adjust(
                "admin_1", "batch-1", new PointsAdminAdjustmentRequest("活动补发", List.of(
                        new PointsAdminAdjustmentItem("user_1", new BigDecimal("100")),
                        new PointsAdminAdjustmentItem("user_2", new BigDecimal("-20")))));

        assertThat(result.grantTotal()).isEqualByComparingTo("100");
        assertThat(result.deductTotal()).isEqualByComparingTo("20");
        verify(repository).adjust(eq("admin_1"), eq("batch-1"), eq("活动补发"), any());
    }

    @Test
    void returnsIdempotentReplayWithoutSecondMutation() {
        PointsAdminAdjustmentRepository repository = mock(PointsAdminAdjustmentRepository.class);
        when(repository.findByIdempotency("batch-1")).thenReturn(Optional.of(batch(false)));

        PointsAdminAdjustmentBatch result = new PointsAdminAdjustmentService(repository).adjust(
                "admin_1", "batch-1", new PointsAdminAdjustmentRequest("活动补发", List.of(
                        new PointsAdminAdjustmentItem("user_1", new BigDecimal("100")))));

        assertThat(result.replayed()).isTrue();
        verify(repository, never()).adjust(any(), any(), any(), any());
    }

    @Test
    void rejectsDuplicateUsersAndZeroDeltaBeforeRepositoryMutation() {
        PointsAdminAdjustmentRepository repository = mock(PointsAdminAdjustmentRepository.class);
        PointsAdminAdjustmentService service = new PointsAdminAdjustmentService(repository);

        assertThatThrownBy(() -> service.adjust("admin_1", "batch-1", new PointsAdminAdjustmentRequest("补发", List.of(
                new PointsAdminAdjustmentItem("user_1", new BigDecimal("1")),
                new PointsAdminAdjustmentItem("user_1", new BigDecimal("2"))))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.adjust("admin_1", "batch-2", new PointsAdminAdjustmentRequest("补发", List.of(
                new PointsAdminAdjustmentItem("user_1", BigDecimal.ZERO)))))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void clampsHistoryLimitToOneThroughOneHundred() {
        PointsAdminAdjustmentRepository repository = mock(PointsAdminAdjustmentRepository.class);
        PointsAdminAdjustmentService service = new PointsAdminAdjustmentService(repository);

        service.listRecent(0);
        service.listRecent(500);
        service.listRecent(20);

        verify(repository).listRecent(1);
        verify(repository).listRecent(100);
        verify(repository).listRecent(20);
    }

    private static PointsAdminAdjustmentBatch batch(boolean replayed) {
        return new PointsAdminAdjustmentBatch("padj_1", "admin_1", "batch-1", "活动补发", 2,
                new BigDecimal("100"), new BigDecimal("20"), OffsetDateTime.parse("2026-08-14T12:00:00Z"), replayed,
                List.of());
    }
}
