package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminDatasetControllerTest {
    private MockMvc mockMvc;
    private AdminDatasetService service;
    private PermissionChecker permissions;

    @BeforeEach
    void setUp() {
        service = mock(AdminDatasetService.class);
        permissions = mock(PermissionChecker.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AdminDatasetController(service, permissions))
                .setControllerAdvice(new AdminDatasetExceptionHandler())
                .build();
    }

    @Test
    void listRequiresAdminDatasetReadPermission() throws Exception {
        when(service.list(any(AdminDatasetQuery.class))).thenReturn(new AdminDatasetPage(List.of(), 0, 1, 50));

        mockMvc.perform(get("/api/v1/admin/datasets")
                        .principal(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("admin", "ses_1"), null, List.of())))
                .andExpect(status().isOk());

        verify(permissions).requirePermission("admin", "ADMIN_DATA_READ");
        verify(service).list(any(AdminDatasetQuery.class));
    }

    @Test
    void missingAuthenticationIsRejected() throws Exception {
        mockMvc.perform(get("/api/v1/admin/datasets"))
                .andExpect(status().isUnauthorized());
    }
}
