package com.helix.quant.template;

import com.helix.quant.entitlement.TemplatePointsService;
import com.helix.quant.strategy.CreateStrategyRequest;
import com.helix.quant.strategy.StrategyCreated;
import com.helix.quant.strategy.StrategyService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 克隆结算。
 *
 * <p>「按最新发布版本克隆」曾经是一条不结算积分的独立捷径，而前端克隆页调的正是它，
 * 克隆价大于 0 的模板因此可以被免费复制。这组测试把两条入口都锁在同一条结算路径上。</p>
 */
class TemplateServiceCloneTest {
    private final TemplateRepository repository = mock(TemplateRepository.class);
    private final StrategyService strategyService = mock(StrategyService.class);
    private final TemplatePointsService templatePoints = mock(TemplatePointsService.class);
    private final TemplateService service = new TemplateService(repository, strategyService, templatePoints);

    private static final Template TEMPLATE = new Template(
            "tpl_1", "均线模板", "1.0.0", "published", "low", "python", "qwesdk", "2.1.0",
            "sha256:abc", Map.of(), "tv_1", OffsetDateTime.parse("2026-01-02T03:04:05Z"));

    private void stubSuccessfulClone() {
        when(strategyService.createFromTemplate(eq("usr_clone"), any(CreateStrategyRequest.class), eq("tv_1")))
                .thenReturn(new StrategyCreated("st_1", "均线模板", null, "draft", "sv_1", 1, "sha256:abc", null));
        when(templatePoints.findCloneStrategyByIdempotency("idem-1")).thenReturn(Optional.empty());
    }

    @Test
    void cloningLatestVersionChargesTheTemplatePrice() {
        when(repository.findCloneSource("tpl_1")).thenReturn(Optional.of(
                new TemplateCloneSource("tv_1", TEMPLATE, "print('hi')", "usr_author", new BigDecimal("30"))));
        stubSuccessfulClone();

        service.cloneTemplate("usr_clone", "tpl_1", "idem-1");

        verify(templatePoints).transferClonePoints(
                "usr_clone", "usr_author", "tv_1", "st_1", new BigDecimal("30"), "idem-1");
    }

    @Test
    void cloningAPinnedVersionChargesTheSameWay() {
        when(repository.findCloneSource("tpl_1", "tv_1")).thenReturn(Optional.of(
                new TemplateCloneSource("tv_1", TEMPLATE, "print('hi')", "usr_author", new BigDecimal("30"))));
        stubSuccessfulClone();

        service.cloneTemplateVersion("usr_clone", "tpl_1", "tv_1", "idem-1");

        verify(templatePoints).transferClonePoints(
                "usr_clone", "usr_author", "tv_1", "st_1", new BigDecimal("30"), "idem-1");
    }

    @Test
    void freeTemplateStillRecordsAZeroAmountEntryForIdempotency() {
        when(repository.findCloneSource("tpl_1")).thenReturn(Optional.of(
                new TemplateCloneSource("tv_1", TEMPLATE, "print('hi')", "usr_author", BigDecimal.ZERO)));
        stubSuccessfulClone();

        service.cloneTemplate("usr_clone", "tpl_1", "idem-1");

        verify(templatePoints).transferClonePoints(
                "usr_clone", "usr_author", "tv_1", "st_1", BigDecimal.ZERO, "idem-1");
    }

    @Test
    void cloneWithoutIdempotencyKeyIsRejected() {
        when(repository.findCloneSource("tpl_1")).thenReturn(Optional.of(
                new TemplateCloneSource("tv_1", TEMPLATE, "print('hi')", "usr_author", new BigDecimal("30"))));

        assertThrows(TemplateValidationException.class,
                () -> service.cloneTemplate("usr_clone", "tpl_1", " "));
    }
}
