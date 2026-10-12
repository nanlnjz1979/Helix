package com.helix.quant.admin;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminStrategyServiceTest {
    private final AdminStrategyRepository repository = mock(AdminStrategyRepository.class);
    private final AdminStrategyService service = new AdminStrategyService(repository);

    @Test
    void listRejectsUnsupportedStatus() {
        assertThatThrownBy(() -> service.list(new AdminStrategyQuery(null, "nope", null, 1, 50)))
                .isInstanceOf(AdminStrategyValidationException.class)
                .hasMessageContaining("策略状态");
    }

    @Test
    void listRejectsPageSizeAboveCap() {
        assertThatThrownBy(() -> service.list(new AdminStrategyQuery(null, null, null, 1, 101)))
                .isInstanceOf(AdminStrategyValidationException.class)
                .hasMessageContaining("pageSize");
    }

    @Test
    void listTrimsFiltersAndAppliesDefaults() {
        when(repository.findPage(any(AdminStrategyQuery.class)))
                .thenReturn(new AdminStrategyPage(List.of(), 0, 1, 50));

        service.list(new AdminStrategyQuery("  codex  ", "active", "  cat_1  ", 0, 0));

        ArgumentCaptor<AdminStrategyQuery> captor = ArgumentCaptor.forClass(AdminStrategyQuery.class);
        verify(repository).findPage(captor.capture());
        AdminStrategyQuery sent = captor.getValue();
        assertThat(sent.q()).isEqualTo("codex");
        assertThat(sent.status()).isEqualTo("active");
        assertThat(sent.categoryId()).isEqualTo("cat_1");
        assertThat(sent.page()).isEqualTo(1);
        assertThat(sent.pageSize()).isEqualTo(50);
    }

    @Test
    void getRejectsBlankId() {
        assertThatThrownBy(() -> service.get("  "))
                .isInstanceOf(AdminStrategyValidationException.class);
    }

    @Test
    void getThrowsNotFoundWhenMissing() {
        when(repository.findById("st_1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get("st_1"))
                .isInstanceOf(AdminStrategyNotFoundException.class);
    }
}
