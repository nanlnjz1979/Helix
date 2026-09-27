package com.helix.quant.template;

import com.helix.quant.entitlement.TemplatePointsService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AdminTemplateReviewServiceTest {
    @Test
    void approvesReviewOnlyAfterSettlingAuthorPublishFee() {
        TemplateReviewRepository repository = mock(TemplateReviewRepository.class);
        TemplatePointsService points = mock(TemplatePointsService.class);
        TemplateReviewRecord review = review("reviewing");
        when(repository.findForUpdate("tpl_1", "tplv_1")).thenReturn(review);
        when(repository.approve("admin", review)).thenReturn(review);

        new AdminTemplateReviewService(repository, points).approve("admin", "tpl_1", "tplv_1");

        verify(points).settlePublishFee("author", "tplv_1");
        verify(repository).approve("admin", review);
    }

    @Test
    void rejectsWithoutReasonAndDoesNotRefund() {
        TemplateReviewRepository repository = mock(TemplateReviewRepository.class);
        TemplatePointsService points = mock(TemplatePointsService.class);

        assertThatThrownBy(() -> new AdminTemplateReviewService(repository, points)
                .reject("admin", "tpl_1", "tplv_1", " "))
                .isInstanceOf(TemplateValidationException.class)
                .hasMessage("驳回原因不能为空");
        verifyNoInteractions(repository, points);
    }

    @Test
    void refundsPublishFeeWhenRejectingReview() {
        TemplateReviewRepository repository = mock(TemplateReviewRepository.class);
        TemplatePointsService points = mock(TemplatePointsService.class);
        TemplateReviewRecord review = review("reviewing");
        when(repository.findForUpdate("tpl_1", "tplv_1")).thenReturn(review);
        when(repository.reject(eq("admin"), eq(review), eq("代码需要补充风险说明"))).thenReturn(review);

        new AdminTemplateReviewService(repository, points).reject("admin", "tpl_1", "tplv_1", "代码需要补充风险说明");

        verify(points).refundPublishFee("author", "tplv_1", "代码需要补充风险说明");
        verify(repository).reject("admin", review, "代码需要补充风险说明");
    }

    private static TemplateReviewRecord review(String status) {
        return new TemplateReviewRecord("tpl_1", "tplv_1", "author", "模板", 1, status,
                new BigDecimal("10"), null);
    }
}
