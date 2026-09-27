package com.helix.quant.auth;

import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

class PrivacyExportControllerTest {
    private MockMvc mockMvc;
    private PrivacyExportService service;

    @BeforeEach
    void setUp() {
        service = mock(PrivacyExportService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new PrivacyExportController(service))
                .setControllerAdvice(new AuthExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void acceptsAnAuthenticatedExportRequest() throws Exception {
        when(service.request("usr_1", "ses_current")).thenReturn(new PrivacyExportResponse(
                "pex_1", "identity_security_metadata_v1", "ready",
                OffsetDateTime.parse("2026-08-16T08:15:00Z"),
                "/api/v1/privacy/export/pex_1"));

        mockMvc.perform(post("/api/v1/privacy/export").principal(authentication("usr_1")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.exportId").value("pex_1"))
                .andExpect(jsonPath("$.downloadUrl").value("/api/v1/privacy/export/pex_1"));
    }

    @Test
    void downloadsJsonAsAnAttachment() throws Exception {
        when(service.download("usr_1", "pex_1")).thenReturn(new PrivacyExportDownload(
                "pex_1", "{\"scope\":\"identity_security_metadata_v1\"}"));

        mockMvc.perform(get("/api/v1/privacy/export/pex_1").principal(authentication("usr_1")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
                .andExpect(content().string("{\"scope\":\"identity_security_metadata_v1\"}"));
    }

    @Test
    void rejectsMissingAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/privacy/export"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_ERROR"));
        verifyNoInteractions(service);
    }

    private static UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_current"), null, List.of());
    }
}
