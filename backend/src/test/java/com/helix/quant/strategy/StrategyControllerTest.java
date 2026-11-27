package com.helix.quant.strategy;

import com.helix.quant.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doNothing;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StrategyControllerTest {
    private MockMvc mockMvc;
    private StrategyService service;
    private StrategyCompiler compiler;
    private com.helix.quant.entitlement.PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(StrategyService.class);
        compiler = mock(StrategyCompiler.class);
        permissions = mock(com.helix.quant.entitlement.PermissionChecker.class);
        doNothing().when(permissions).requirePermission(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(new StrategyController(service, permissions, compiler))
                .setControllerAdvice(new StrategyExceptionHandler(), new com.helix.quant.system.AuthorizationExceptionHandler()).build();
    }

    @Test
    void listsStrategiesForAuthenticatedOwnerUsingPageContract() throws Exception {
        when(service.list("usr_1", 50)).thenReturn(new StrategyPage(
                List.of(new StrategySummary("st_1", "均线策略", "趋势策略", "draft", "sv_1", "趋势策略",
                        OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC),
                        0.3099, -0.0453, null,
                        "bt_1",
                        OffsetDateTime.of(2026, 9, 27, 10, 25, 0, 0, ZoneOffset.UTC),
                        LocalDate.of(2022, 1, 1),
                        LocalDate.of(2026, 11, 3),
                        "2026-11-02",
                        3,
                        List.of())),
                new PageInfo(null, false, 1, 50)));

        mockMvc.perform(get("/api/v1/strategies")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("st_1"))
                .andExpect(jsonPath("$.items[0].name").value("均线策略"))
                .andExpect(jsonPath("$.items[0].description").value("趋势策略"))
                .andExpect(jsonPath("$.items[0].strategyType").value("趋势策略"))
                .andExpect(jsonPath("$.items[0].updatedAt").value("2026-08-13T10:00:00Z"))
                .andExpect(jsonPath("$.items[0].lastTotalReturn").value(0.3099))
                .andExpect(jsonPath("$.items[0].lastMaxDrawdown").value(-0.0453))
                .andExpect(jsonPath("$.items[0].lastAnnualizedReturn").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.items[0].lastSuccessfulRunId").value("bt_1"))
                .andExpect(jsonPath("$.items[0].lastBacktestAt").value("2026-09-27T10:25:00Z"))
                .andExpect(jsonPath("$.items[0].lastBacktestStartDate").value("2022-01-01"))
                .andExpect(jsonPath("$.items[0].lastBacktestEndDate").value("2026-11-03"))
                .andExpect(jsonPath("$.items[0].lastBacktestDatasetVersion").value("2026-11-02"))
                .andExpect(jsonPath("$.items[0].lastBacktestStrategyVersionNo").value(3))
                .andExpect(jsonPath("$.page.hasNext").value(false));
    }

    @Test
    void rejectsMissingAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/strategies"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createsDraftStrategyAndFirstVersionForAuthenticatedOwner() throws Exception {
        StrategyCreated created = new StrategyCreated(
                "st_1", "均线策略", "技术指标", "draft", "sv_1", 1,
                "sha256:abc", OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC));
        when(service.create(eq("usr_1"), any(CreateStrategyRequest.class))).thenReturn(created);

        mockMvc.perform(post("/api/v1/strategies")
                        .contentType(APPLICATION_JSON)
                        .content("{\"name\":\"均线策略\",\"description\":\"趋势策略\","
                                + "\"strategyType\":\"技术指标\",\"code\":\"print(1)\","
                                + "\"parameters\":{\"window\":20}}")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("st_1"))
                .andExpect(jsonPath("$.currentVersionId").value("sv_1"))
                .andExpect(jsonPath("$.versionNo").value(1));

        verify(service).create(eq("usr_1"), any(CreateStrategyRequest.class));
    }

    @Test
    void listsVersionSummariesWithoutReturningSourceCode() throws Exception {
        when(service.listVersions("usr_1", "st_1")).thenReturn(new StrategyVersionPage(List.of(
                new StrategyVersionSummary("sv_1", 1, "draft", "sha256:abc", null,
                        OffsetDateTime.of(2026, 8, 13, 10, 0, 0, 0, ZoneOffset.UTC)))));

        mockMvc.perform(get("/api/v1/strategies/st_1/versions")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("sv_1"))
                .andExpect(jsonPath("$.items[0].versionNo").value(1))
                .andExpect(jsonPath("$.items[0].codeHash").value("sha256:abc"))
                .andExpect(jsonPath("$.items[0].code").doesNotExist());
    }

    @Test
    void updatesStrategyByCreatingANewVersion() throws Exception {
        StrategyUpdated updated = new StrategyUpdated(
                "st_1", "均线策略 v2", "技术指标", "draft", "sv_2", 2,
                "sha256:def", OffsetDateTime.of(2026, 8, 13, 11, 0, 0, 0, ZoneOffset.UTC));
        when(service.update(eq("usr_1"), eq("st_1"), any(UpdateStrategyRequest.class))).thenReturn(updated);

        mockMvc.perform(patch("/api/v1/strategies/st_1")
                        .contentType(APPLICATION_JSON)
                        .content("{\"name\":\"均线策略 v2\",\"description\":\"更新描述\","
                                + "\"strategyType\":\"技术指标\",\"code\":\"print(2)\","
                                + "\"parameters\":{\"window\":30}}")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentVersionId").value("sv_2"))
                .andExpect(jsonPath("$.versionNo").value(2));

        verify(service).update(eq("usr_1"), eq("st_1"), any(UpdateStrategyRequest.class));
    }

    @Test
    void deletesStrategyForAuthenticatedOwnerAndReturnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/v1/strategies/st_1")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isNoContent());

        verify(permissions).requirePermission("usr_1", "STRATEGY_WRITE");
        verify(service).delete("usr_1", "st_1");
    }

    @Test
    void rejectsStrategyWriteWithoutPermission() throws Exception {
        org.mockito.Mockito.doThrow(new com.helix.quant.entitlement.PermissionDeniedException("STRATEGY_WRITE"))
                .when(permissions).requirePermission("usr_1", "STRATEGY_WRITE");

        mockMvc.perform(post("/api/v1/strategies")
                        .contentType(APPLICATION_JSON)
                        .content("{\"name\":\"均线策略\",\"code\":\"print(1)\"}")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
    }

    @Test
    void compilesSubmittedEditorCodeForTheOwner() throws Exception {
        when(compiler.compile(eq("def initialize(context):\n    pass\n"), eq("qwesdk_callback_v1")))
                .thenReturn(new StrategyCompileResult(
                        "success", "sha256:abc", "qwesdk_callback_v1",
                        java.util.List.of("initialize", "handle_data"), java.util.List.of(), "编译成功"));

        mockMvc.perform(post("/api/v1/strategies/st_1/compile")
                        .contentType(APPLICATION_JSON)
                        .content("{\"code\":\"def initialize(context):\\n    pass\\n\"}")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, java.util.List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("success"))
                .andExpect(jsonPath("$.codeHash").value("sha256:abc"))
                .andExpect(jsonPath("$.symbols[0]").value("initialize"));

        verify(permissions).requirePermission("usr_1", "STRATEGY_READ");
        verify(service).get("usr_1", "st_1");
        verify(compiler).compile("def initialize(context):\n    pass\n", "qwesdk_callback_v1");
    }

    @Test
    void compilesDraftSourceWithoutAStrategyId() throws Exception {
        when(compiler.compile(eq("def initialize(context):\n    pass\n"), eq("qwesdk_callback_v1")))
                .thenReturn(new StrategyCompileResult(
                        "success", "sha256:abc", "qwesdk_callback_v1",
                        java.util.List.of("initialize", "handle_data"), java.util.List.of(), "编译成功"));

        mockMvc.perform(post("/api/v1/strategies/compile")
                        .contentType(APPLICATION_JSON)
                        .content("{\"code\":\"def initialize(context):\\n    pass\\n\"}")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, java.util.List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("success"));

        verify(permissions).requirePermission("usr_1", "STRATEGY_READ");
        // 草稿编译不带 strategyId，因此不做归属校验（不查策略）。
        verify(service, org.mockito.Mockito.never())
                .get(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void rejectsCompileWithoutAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/strategies/st_1/compile")
                        .contentType(APPLICATION_JSON)
                        .content("{\"code\":\"print(1)\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsBlankCompileCode() throws Exception {
        mockMvc.perform(post("/api/v1/strategies/st_1/compile")
                        .contentType(APPLICATION_JSON)
                        .content("{\"code\":\"  \"}")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, java.util.List.of())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
