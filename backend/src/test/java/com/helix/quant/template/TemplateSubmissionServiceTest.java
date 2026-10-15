package com.helix.quant.template;

import com.helix.quant.entitlement.TemplatePointsOperation;
import com.helix.quant.entitlement.TemplatePointsService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TemplateSubmissionServiceTest {
    @Test
    void rejectsClonePriceOutsidePublishedPolicy() {
        TemplateSubmissionRepository repository = mock(TemplateSubmissionRepository.class);
        when(repository.currentPolicy()).thenReturn(policy());
        TemplateSubmissionService service = new TemplateSubmissionService(repository, mock(TemplatePointsService.class));

        assertThatThrownBy(() -> service.createDraft("user_1", request(new BigDecimal("101"))))
                .isInstanceOf(TemplateValidationException.class)
                .hasMessage("模板克隆价格超出管理员配置范围");
        verify(repository, never()).createDraft(any(), any(), any());
    }

    @Test
    void normalizesTagsBeforeCreatingDraft() {
        TemplateSubmissionRepository repository = mock(TemplateSubmissionRepository.class);
        when(repository.currentPolicy()).thenReturn(policy());
        TemplateSubmissionService service = new TemplateSubmissionService(repository, mock(TemplatePointsService.class));

        service.createDraft("user_1", new TemplateSubmissionRequest("  动量模板 ", null,
                List.of(" Trend ", "trend", "quality"), "low", "python", "qwesdk", "2.1", "print(1)",
                Map.of(), new BigDecimal("5")));

        verify(repository).createDraft(eq("user_1"), argThat(value -> value.name().equals("动量模板")
                && value.tags().equals(List.of("trend", "quality"))), eq(policy()));
    }

    @Test
    void submitsDraftOnlyAfterHoldingConfiguredPublishFee() {
        TemplateSubmissionRepository repository = mock(TemplateSubmissionRepository.class);
        TemplatePointsService points = mock(TemplatePointsService.class);
        when(repository.currentPolicy()).thenReturn(policy());
        when(points.holdPublishFee("user_1", "version_1", new BigDecimal("10")))
                .thenReturn(new TemplatePointsOperation("hold", "version_1", "HOLD", new BigDecimal("10"), "key", null, null, null));
        when(repository.submitReview("user_1", "template_1", "version_1", policy()))
                .thenReturn(null);
        new TemplateSubmissionService(repository, points).submitReview("user_1", "template_1", "version_1");

        verify(points).holdPublishFee("user_1", "version_1", new BigDecimal("10"));
        verify(repository).submitReview("user_1", "template_1", "version_1", policy());
    }

    @Test
    void withdrawsReviewAndRefundsTheFrozenPublishFee() {
        TemplateSubmissionRepository repository = mock(TemplateSubmissionRepository.class);
        TemplatePointsService points = mock(TemplatePointsService.class);
        when(repository.withdrawReview("user_1", "template_1", "version_1")).thenReturn(null);

        new TemplateSubmissionService(repository, points).withdrawReview("user_1", "template_1", "version_1");

        verify(repository).withdrawReview("user_1", "template_1", "version_1");
        // 撤回等于这次发布作废，提交时冻结的发布费要原样退回去
        verify(points).refundPublishFee("user_1", "version_1", "template_withdrawn");
    }

    @Test
    void deletesVersionThroughRepository() {
        TemplateSubmissionRepository repository = mock(TemplateSubmissionRepository.class);

        new TemplateSubmissionService(repository, mock(TemplatePointsService.class))
                .deleteVersion("user_1", "template_1", "version_1");

        verify(repository).deleteVersion("user_1", "template_1", "version_1");
    }

    private static TemplatePolicy policy() {
        return new TemplatePolicy(1, new BigDecimal("10"), BigDecimal.ZERO, new BigDecimal("100"), 8, 32,
                "published", null);
    }

    private static TemplateSubmissionRequest request(BigDecimal price) {
        return new TemplateSubmissionRequest("模板", null, List.of("trend"), "low", "python",
                "qwesdk", "2.1", "print(1)", Map.of(), price);
    }
}
