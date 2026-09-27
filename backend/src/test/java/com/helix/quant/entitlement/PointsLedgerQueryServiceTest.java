package com.helix.quant.entitlement;

import com.helix.quant.strategy.PageInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PointsLedgerQueryServiceTest {
    @Test
    void appliesDefaultAndMaximumPageSizeWithoutChangingTheCursor() {
        PointsLedgerQueryRepository repository = mock(PointsLedgerQueryRepository.class);
        PointsLedgerPage page = new PointsLedgerPage(List.of(), new PageInfo(null, false, 50, 0));
        when(repository.findPage("usr_1", "cursor-1", 50)).thenReturn(page);
        PointsLedgerQueryService service = new PointsLedgerQueryService(repository);

        assertThat(service.list("usr_1", "cursor-1", null)).isSameAs(page);
        verify(repository).findPage("usr_1", "cursor-1", 50);
    }

    @Test
    void rejectsPageSizesOutsideTheOpenApiRange() {
        PointsLedgerQueryService service = new PointsLedgerQueryService(mock(PointsLedgerQueryRepository.class));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.list("usr_1", null, 201))
                .isInstanceOf(PointsLedgerValidationException.class)
                .hasMessage("pageSize 必须在 1 到 200 之间");
    }
}
