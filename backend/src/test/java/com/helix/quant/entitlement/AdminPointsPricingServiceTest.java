package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminPointsPricingServiceTest {
    @Test
    void createsDraftWithValidatedBacktestRules() {
        AdminPointsPricingRepository repository = mock(AdminPointsPricingRepository.class);
        when(repository.findByIdempotency("cat_strategy_user", "draft-1")).thenReturn(Optional.empty());
        when(repository.createDraft(
                "usr_admin", "cat_strategy_user", "draft-1", "调整普通用户价格",
                new AdminPointsPricingRule(new BigDecimal("5.0000"), new BigDecimal("0.5000"),
                        new BigDecimal("0.0000"), new BigDecimal("3.0000"), 300)))
                .thenReturn(version(false));

        AdminPointsPricingVersion result = new AdminPointsPricingService(repository).createDraft(
                "usr_admin", "cat_strategy_user", "draft-1", new AdminPointsPricingRequest(
                        new BigDecimal("5.0000"), new BigDecimal("0.5000"), new BigDecimal("0.0000"),
                        new BigDecimal("3.0000"), 300, "调整普通用户价格"));

        assertEquals("draft", result.status());
        assertEquals(2, result.versionNo());
        assertEquals(new BigDecimal("5.0000"), result.rule().basePoints());
        verify(repository).createDraft(
                "usr_admin", "cat_strategy_user", "draft-1", "调整普通用户价格",
                new AdminPointsPricingRule(new BigDecimal("5.0000"), new BigDecimal("0.5000"),
                        new BigDecimal("0.0000"), new BigDecimal("3.0000"), 300));
    }

    @Test
    void returnsExistingDraftForRepeatedIdempotencyKey() {
        AdminPointsPricingRepository repository = mock(AdminPointsPricingRepository.class);
        when(repository.findByIdempotency("cat_strategy_user", "draft-1"))
                .thenReturn(Optional.of(version(false)));

        AdminPointsPricingVersion result = new AdminPointsPricingService(repository).createDraft(
                "usr_admin", "cat_strategy_user", "draft-1", new AdminPointsPricingRequest(
                        new BigDecimal("5"), new BigDecimal("0.5"), BigDecimal.ZERO,
                        new BigDecimal("3"), 300, "重复提交"));

        assertEquals(true, result.replayed());
    }

    @Test
    void rejectsNegativeScaleAndInvalidTtl() {
        AdminPointsPricingService service = new AdminPointsPricingService(mock(AdminPointsPricingRepository.class));

        assertThrows(IllegalArgumentException.class, () -> service.createDraft(
                "usr_admin", "cat_strategy_user", "draft-1", new AdminPointsPricingRequest(
                        new BigDecimal("-1"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        300, "理由")));
        assertThrows(IllegalArgumentException.class, () -> service.createDraft(
                "usr_admin", "cat_strategy_user", "draft-2", new AdminPointsPricingRequest(
                        new BigDecimal("1.00001"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        300, "理由")));
        assertThrows(IllegalArgumentException.class, () -> service.createDraft(
                "usr_admin", "cat_strategy_user", "draft-3", new AdminPointsPricingRequest(
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        0, "理由")));
    }

    @Test
    void rejectsBlankReasonAndIdempotencyKey() {
        AdminPointsPricingService service = new AdminPointsPricingService(mock(AdminPointsPricingRepository.class));
        AdminPointsPricingRequest request = new AdminPointsPricingRequest(
                BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE, 300, " ");

        assertThrows(IllegalArgumentException.class, () -> service.createDraft(
                "usr_admin", "cat_strategy_user", "draft-1", request));
        assertThrows(IllegalArgumentException.class, () -> service.createDraft(
                "usr_admin", "cat_strategy_user", " ", request));
    }

    private static AdminPointsPricingVersion version(boolean replayed) {
        return new AdminPointsPricingVersion("mcpv_2", "cat_strategy_user", 2, "draft",
                new AdminPointsPricingRule(new BigDecimal("5.0000"), new BigDecimal("0.5000"),
                        BigDecimal.ZERO.setScale(4), new BigDecimal("3.0000"), 300),
                OffsetDateTime.parse("2026-08-18T10:00:00Z"), null, replayed);
    }
}
