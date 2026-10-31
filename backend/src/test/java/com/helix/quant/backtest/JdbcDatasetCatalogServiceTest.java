package com.helix.quant.backtest;

import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class JdbcDatasetCatalogServiceTest {
    @Test
    void onlyListsDatasetsAuthorizedForTheAuthenticatedUser() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        DatasetAuthorizationChecker authorizations = mock(DatasetAuthorizationChecker.class);
        DatasetVersionSummary publicDataset = dataset("public-dataset");
        DatasetVersionSummary restrictedDataset = dataset("restricted-dataset");
        doReturn(List.of(publicDataset, restrictedDataset)).when(jdbc)
                .query(anyString(), any(RowMapper.class));
        org.mockito.Mockito.when(authorizations.hasAccess("usr_1", "public-dataset", "2026-08-11"))
                .thenReturn(true);
        org.mockito.Mockito.when(authorizations.hasAccess("usr_1", "restricted-dataset", "2026-08-11"))
                .thenReturn(false);

        DatasetVersionPage page = new JdbcDatasetCatalogService(jdbc, authorizations).listReady("usr_1");

        assertThat(page.items()).containsExactly(publicDataset);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class));
        assertThat(sql.getValue())
                .contains("backtestDailyExecution")
                .contains("catalogOnly")
                .contains("schemaVersion")
                .contains("manifest_json->>'market' AS market");
        verify(authorizations).hasAccess("usr_1", "public-dataset", "2026-08-11");
        verify(authorizations).hasAccess("usr_1", "restricted-dataset", "2026-08-11");
    }

    private static DatasetVersionSummary dataset(String id) {
        return new DatasetVersionSummary(id, "2026-08-11", "sha256:abc", "前复权",
                LocalDate.parse("2020-01-01"), LocalDate.parse("2026-08-11"), "ready");
    }
}
