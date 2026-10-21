package com.helix.quant.template;

import com.helix.quant.strategy.PageInfo;
import com.helix.quant.strategy.StrategyCreated;
import com.helix.quant.entitlement.PermissionChecker;
import com.helix.quant.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TemplateControllerTest {
    private MockMvc mockMvc;
    private TemplateService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(TemplateService.class);
        permissions = mock(PermissionChecker.class);
        doNothing().when(permissions).requirePermission(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        mockMvc = MockMvcBuilders.standaloneSetup(new TemplateController(service, permissions))
                .setControllerAdvice(new TemplateExceptionHandler())
                .build();
    }

    @Test
    void listsPublishedTemplateMetadataWithoutAuthentication() throws Exception {
        when(service.list("均线", "low", null, null, 10)).thenReturn(new TemplatePage(
                List.of(new Template("tpl_1", "均线模板", "1.0.0", "published", "low",
                        "python", "qwesdk", "2.1.0", "sha256:abc", Map.of("window", Map.of("type", "integer")),
                        "tv_1", java.time.OffsetDateTime.parse("2026-01-02T03:04:05Z"))),
                new PageInfo(null, false, 10, 1),
                new TemplateCatalogSummary(3, 2, 1)));

        mockMvc.perform(get("/api/v1/templates")
                        .param("q", "均线")
                        .param("riskLevel", "low")
                        .param("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("tpl_1"))
                .andExpect(jsonPath("$.items[0].name").value("均线模板"))
                .andExpect(jsonPath("$.items[0].language").value("python"))
                .andExpect(jsonPath("$.items[0].templateVersionId").value("tv_1"))
                .andExpect(jsonPath("$.items[0].parameterSchema.window.type").value("integer"))
                .andExpect(jsonPath("$.summary.total").value(3))
                .andExpect(jsonPath("$.summary.published").value(2))
                .andExpect(jsonPath("$.summary.offline").value(1))
                .andExpect(jsonPath("$.page.hasNext").value(false));

        verify(service).list("均线", "low", null, null, 10);
    }

    @Test
    void forwardsStatusFilterToService() throws Exception {
        when(service.list(null, null, "offline", null, 50)).thenReturn(new TemplatePage(
                List.of(), new PageInfo(null, false, 50, 0), new TemplateCatalogSummary(0, 0, 0)));

        mockMvc.perform(get("/api/v1/templates").param("status", "offline"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.offline").value(0));

        verify(service).list(null, null, "offline", null, 50);
    }

    @Test
    void returnsTemplateDetailsById() throws Exception {
        when(service.get("tpl_1")).thenReturn(new Template(
                "tpl_1", "均线模板", "1.0.0", "published", "low", "python", "qwesdk",
                "2.1.0", "sha256:abc", Map.of(), "tv_1", null));

        mockMvc.perform(get("/api/v1/templates/tpl_1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("tpl_1"))
                .andExpect(jsonPath("$.status").value("published"))
                .andExpect(jsonPath("$.templateVersionId").value("tv_1"));
    }

    @Test
    void mapsMissingTemplateToNotFound() throws Exception {
        when(service.get("missing")).thenThrow(new TemplateNotFoundException("missing"));

        mockMvc.perform(get("/api/v1/templates/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEMPLATE_NOT_FOUND"));
    }

    @Test
    void clonesTemplateForAuthenticatedOwnerUsingServerSideSource() throws Exception {
        when(service.cloneTemplate("usr_1", "tpl_1", "idem-clone-1")).thenReturn(new StrategyCreated(
                "st_1", "均线模板", null, "draft", "sv_1", 1, "sha256:abc", null));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                        "/api/v1/templates/tpl_1/clone")
                        .header("Idempotency-Key", "idem-clone-1")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("st_1"))
                .andExpect(jsonPath("$.currentVersionId").value("sv_1"));

        verify(permissions).requirePermission("usr_1", "STRATEGY_WRITE");
        verify(service).cloneTemplate("usr_1", "tpl_1", "idem-clone-1");
    }
}
