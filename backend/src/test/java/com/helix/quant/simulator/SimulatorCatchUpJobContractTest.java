package com.helix.quant.simulator;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SimulatorCatchUpJobContractTest {
    @Test
    void openApiDefinesDurableCatchUpJobOperationsWithoutChangingLegacyResponse() throws IOException {
        String openApi = Files.readString(Path.of("../docs/current/api/openapi.yaml"));
        String legacyOperation = openApi.substring(openApi.indexOf("/api/v1/simulator/sessions/{sessionId}/advances:catchUp:"),
                openApi.indexOf("/api/v1/simulator/sessions/{sessionId}/catch-up-jobs:"));

        assertThat(openApi)
                .contains("/api/v1/simulator/sessions/{sessionId}/catch-up-jobs:")
                .contains("/api/v1/simulator/sessions/{sessionId}/catch-up-jobs/{jobId}:")
                .contains("SimulatorCatchUpJobCreateResponse")
                .contains("SimulatorCatchUpJobResponse");
        assertThat(legacyOperation)
                .contains("deprecated: true")
                .contains("SimulatorCatchUpResponse");
    }

    @Test
    void migrationConstrainsActiveCatchUpJobsAndActiveAdvancesPerSession() throws IOException {
        String migration = Files.readString(Path.of("src/main/resources/db/migration/V054__simulator_catch_up_jobs.sql"));

        assertThat(migration)
                .contains("uq_simulator_catch_up_active_session")
                .contains("WHERE status IN ('QUEUED', 'RUNNING')")
                .contains("idx_simulator_catch_up_claims")
                .contains("uq_simulator_day_advances_in_flight_session");
    }
}
