package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TemplatePointsServiceTest {
    @Test
    void holdsPublishFeeThroughTemplateLedger() {
        TemplatePointsRepository repository = mock(TemplatePointsRepository.class);
        TemplatePointsOperation operation = operation("hold_1", "tplv_1", "HOLD", "10");
        when(repository.holdPublishFee("user_1", "tplv_1", new BigDecimal("10"))).thenReturn(operation);

        TemplatePointsOperation result = new TemplatePointsService(repository)
                .holdPublishFee("user_1", "tplv_1", new BigDecimal("10"));

        assertThat(result.status()).isEqualTo("HOLD");
        verify(repository).holdPublishFee("user_1", "tplv_1", new BigDecimal("10"));
    }

    @Test
    void rejectsInvalidPublishFeeBeforeRepositoryMutation() {
        TemplatePointsRepository repository = mock(TemplatePointsRepository.class);
        TemplatePointsService service = new TemplatePointsService(repository);

        assertThatThrownBy(() -> service.holdPublishFee("user_1", "tplv_1", BigDecimal.ZERO))
                .isInstanceOf(TemplatePointsException.class)
                .hasMessage("模板发布费必须大于零");
        verifyNoInteractions(repository);
    }

    @Test
    void returnsExistingTransferForIdempotencyReplay() {
        TemplatePointsRepository repository = mock(TemplatePointsRepository.class);
        TemplatePointsOperation existing = operation("transfer_1", "tplv_1", "TRANSFERRED", "5");
        when(repository.findTransferByIdempotency("clone-key")).thenReturn(Optional.of(existing));

        TemplatePointsOperation result = new TemplatePointsService(repository).transferClonePoints(
                "buyer", "author", "tplv_1", "st_1", new BigDecimal("5"), "clone-key");

        assertThat(result).isEqualTo(existing);
        verify(repository, never()).transferClonePoints(any(), any(), any(), any(), any(), any());
    }

    @Test
    void doesNotChargeSelfClone() {
        TemplatePointsRepository repository = mock(TemplatePointsRepository.class);
        TemplatePointsOperation expected = operation("self_1", "tplv_1", "SELF_CLONE", "0");
        when(repository.recordSelfClone("author", "tplv_1", "st_1", "self-key")).thenReturn(expected);

        TemplatePointsOperation result = new TemplatePointsService(repository).transferClonePoints(
                "author", "author", "tplv_1", "st_1", new BigDecimal("20"), "self-key");

        assertThat(result.status()).isEqualTo("SELF_CLONE");
        verify(repository).recordSelfClone("author", "tplv_1", "st_1", "self-key");
        verify(repository, never()).transferClonePoints(any(), any(), any(), any(), any(), any());
    }

    private static TemplatePointsOperation operation(String id, String versionId, String status, String amount) {
        return new TemplatePointsOperation(id, versionId, status, new BigDecimal(amount), "key", null, null, null);
    }
}
