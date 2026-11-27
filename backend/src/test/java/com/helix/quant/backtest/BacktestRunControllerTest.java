package com.helix.quant.backtest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.startsWith;
import com.helix.quant.auth.AuthPrincipal;

class BacktestRunControllerTest {
    private MockMvc mockMvc;
    private BacktestRunRepository repository;
    private BacktestRunService service;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private com.helix.quant.entitlement.PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        repository = mock(BacktestRunRepository.class);
        service = new BacktestRunService(repository, objectMapper);
        permissions = mock(com.helix.quant.entitlement.PermissionChecker.class);
        doNothing().when(permissions).requirePermission(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestRunController(service, true, permissions))
                .setControllerAdvice(new BacktestExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void listReturnsOwnedRunsWithPageMetadata() throws Exception {
        when(repository.findPage("user-1", null, null, 50))
                .thenReturn(new BacktestRunPage(List.of(), new com.helix.quant.strategy.PageInfo(null, false, 50, 0)));
        when(repository.findPage("user-1", "running", "cursor-1", 25))
                .thenReturn(new BacktestRunPage(List.of(), new com.helix.quant.strategy.PageInfo(null, false, 25, 0)));

        mockMvc.perform(get("/api/v1/backtests")
                        .header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.page.hasNext").value(false));

        mockMvc.perform(get("/api/v1/backtests")
                        .param("status", "running")
                        .param("cursor", "cursor-1")
                        .param("pageSize", "25")
                        .header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isOk());
        verify(repository).findPage("user-1", "running", "cursor-1", 25);
        verify(permissions, never()).requirePermission(eq("user-1"), eq("BACKTEST_READ"));
    }

    @Test
    void createReturnsAccepted() throws Exception {
        when(repository.findByIdempotencyKey("user-1", "idem-123")).thenReturn(java.util.Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/api/v1/backtests")
                        .header("Idempotency-Key", "idem-123")
                        .header("X-Helix-User-Id", "user-1")
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.runId").value(startsWith("bt_")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Location", startsWith("/api/v1/backtests/bt_")));
    }

    @Test
    void createAcceptsRequestWithoutSymbolsField() throws Exception {
        when(repository.findByIdempotencyKey("user-1", "idem-auto-universe"))
                .thenReturn(java.util.Optional.empty());
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));
        ObjectNode body = objectMapper.valueToTree(request());
        body.remove("symbols");

        mockMvc.perform(post("/api/v1/backtests")
                        .header("Idempotency-Key", "idem-auto-universe")
                        .header("X-Helix-User-Id", "user-1")
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requestSnapshot.symbols").isArray())
                .andExpect(jsonPath("$.requestSnapshot.symbols").isEmpty());
    }

    @Test
    void missingManifestHashReturnsBadRequest() throws Exception {
        CreateBacktestRequest invalid = new CreateBacktestRequest(
                "sv-1", Map.of(), new CreateBacktestRequest.Dataset("data", "v1", "", "前复权"),
                new CreateBacktestRequest.DateRange(LocalDate.parse("2024-01-01"), LocalDate.parse("2024-01-02")),
                new BigDecimal("100"), "000300.SH", null, null);

        mockMvc.perform(post("/api/v1/backtests")
                        .header("Idempotency-Key", "idem-123")
                        .header("X-Helix-User-Id", "user-1")
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void disabledDevelopmentIdentityReturnsServiceUnavailable() throws Exception {
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestRunController(service, false, permissions))
                .setControllerAdvice(new BacktestExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler()).build();

        mockMvc.perform(get("/api/v1/backtests/bt_1").header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AUTH_NOT_CONFIGURED"));
    }

    @Test
    void rejectsBacktestCreationWithoutPermission() throws Exception {
        org.mockito.Mockito.doThrow(new com.helix.quant.entitlement.PermissionDeniedException("BACKTEST_CREATE"))
                .when(permissions).requirePermission("user-1", "BACKTEST_CREATE");

        mockMvc.perform(post("/api/v1/backtests")
                        .header("Idempotency-Key", "idem-123")
                        .header("X-Helix-User-Id", "user-1")
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    @Test
    void retryReturnsAcceptedAndNewRunLocation() throws Exception {
        BacktestRunSnapshot failed = new BacktestRunSnapshot(
                "bt_failed", "user-1", "sv-1", BacktestRunStatus.FAILED, 100, null, "old-idem",
                Map.of(
                        "strategyVersionId", "sv-1",
                        "parameters", Map.of(),
                        "dataset", Map.of("id", "data", "version", "v1",
                                "manifestHash", "sha256:manifest", "adjustmentMode", "后复权"),
                        "dateRange", Map.of("start", "2024-01-01", "end", "2024-01-02"),
                        "initialCapital", "100", "benchmark", "000300.SH",
                        "symbols", List.of("000001.SZ")),
                java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
        when(repository.findByIdempotencyKey("user-1", "retry-key")).thenReturn(java.util.Optional.empty());
        when(repository.findByIdForOwner("bt_failed", "user-1")).thenReturn(java.util.Optional.of(failed));
        when(repository.insert(any(BacktestRunSnapshot.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/api/v1/backtests/bt_failed/retry")
                        .header("Idempotency-Key", "retry-key")
                        .header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.parentRunId").value("bt_failed"))
                .andExpect(jsonPath("$.retryNo").value(1))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Location", startsWith("/api/v1/backtests/bt_")));
    }

    @Test
    void replayReturnsAcceptedForTheOriginalRun() throws Exception {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        service = new BacktestRunService(repository, null, outbox, objectMapper);
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestRunController(service, true, permissions))
                .setControllerAdvice(new BacktestExceptionHandler(),
                        new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
        BacktestRunSnapshot queued = new BacktestRunSnapshot(
                "bt_replay", "user-1", "sv-1", BacktestRunStatus.QUEUED, 0, "queued",
                "idem-original", Map.of("strategyVersionId", "sv-1"),
                java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
        when(repository.findByIdForUpdate("bt_replay")).thenReturn(java.util.Optional.of(queued));
        when(outbox.requeueSubmission("bt_replay")).thenReturn(true);

        mockMvc.perform(post("/api/v1/backtests/bt_replay/replay")
                        .header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/backtests/bt_replay"))
                .andExpect(jsonPath("$.runId").value("bt_replay"))
                .andExpect(jsonPath("$.status").value("QUEUED"));

        verify(permissions).requirePermission("user-1", "BACKTEST_CREATE");
        verify(outbox).requeueSubmission("bt_replay");
    }

    @Test
    void replayReturnsConflictWhenRunIsNotQueued() throws Exception {
        OutboxEventRepository outbox = mock(OutboxEventRepository.class);
        service = new BacktestRunService(repository, null, outbox, objectMapper);
        mockMvc = MockMvcBuilders.standaloneSetup(new BacktestRunController(service, true, permissions))
                .setControllerAdvice(new BacktestExceptionHandler(),
                        new com.helix.quant.system.AuthorizationExceptionHandler())
                .build();
        BacktestRunSnapshot failed = new BacktestRunSnapshot(
                "bt_replay", "user-1", "sv-1", BacktestRunStatus.FAILED, 100, "failed",
                "idem-original", Map.of(), java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
        when(repository.findByIdForUpdate("bt_replay")).thenReturn(java.util.Optional.of(failed));

        mockMvc.perform(post("/api/v1/backtests/bt_replay/replay")
                        .header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BACKTEST_REPLAY_NOT_ALLOWED"));

        verify(outbox, never()).requeueSubmission(any());
    }

    @Test
    void replayRequiresBacktestCreatePermission() throws Exception {
        org.mockito.Mockito.doThrow(new com.helix.quant.entitlement.PermissionDeniedException("BACKTEST_CREATE"))
                .when(permissions).requirePermission("user-1", "BACKTEST_CREATE");

        mockMvc.perform(post("/api/v1/backtests/bt_replay/replay")
                        .header("X-Helix-User-Id", "user-1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));

        verify(repository, never()).findByIdForUpdate(any());
    }

    private static CreateBacktestRequest request() {
        return new CreateBacktestRequest("sv-1", Map.of("shortWindow", 5),
                new CreateBacktestRequest.Dataset("data", "v1", "sha256:manifest", "后复权"),
                new CreateBacktestRequest.DateRange(LocalDate.parse("2024-01-01"), LocalDate.parse("2024-01-02")),
                new BigDecimal("100"), "000300.SH", null, null);
    }

}
