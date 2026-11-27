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
    void catchUpMaxDaysIsNotCappedAtTwenty() throws IOException {
        String openApi = Files.readString(Path.of("../docs/current/api/openapi.yaml"));

        // 一次「推进到最新」应该能覆盖到数据集最新日，而不是让用户每 20 天点一次。
        // 契约里 maxDays 的上限必须跟着放开，否则参数会被服务端截断。
        // 精确断言：catch-up 相关的 maxDays 与天数上限都要放开，
        // 但页面分页等其它接口的上限不受影响。
        assertThat(openApi).doesNotContain("name: maxDays, in: query, schema: {type: integer, minimum: 1, maximum: 20");
        assertThat(openApi).contains("name: maxDays, in: query, schema: {type: integer, minimum: 1, maximum: 250");
        assertThat(openApi).doesNotContain("requestedDays: {type: integer, minimum: 0, maximum: 20}");
        assertThat(SimulatorAdvanceService.MAX_CATCH_UP_DAYS).isGreaterThan(20);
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
