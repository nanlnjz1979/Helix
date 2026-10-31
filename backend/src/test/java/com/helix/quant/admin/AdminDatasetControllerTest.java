package com.helix.quant.admin;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.entitlement.PermissionChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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

    @Test
    void listPassesAdjustmentModeFilterThrough() throws Exception {
        when(service.list(any(AdminDatasetQuery.class))).thenReturn(new AdminDatasetPage(List.of(), 0, 1, 50));

        mockMvc.perform(get("/api/v1/admin/datasets").param("adjustmentMode", "hfq").principal(admin()))
                .andExpect(status().isOk());

        ArgumentCaptor<AdminDatasetQuery> captor = ArgumentCaptor.forClass(AdminDatasetQuery.class);
        verify(service).list(captor.capture());
        assertThat(captor.getValue().adjustmentMode()).isEqualTo("hfq");
    }

    @Test
    void listPassesExecutionCapabilityFilterThrough() throws Exception {
        when(service.list(any(AdminDatasetQuery.class))).thenReturn(new AdminDatasetPage(List.of(), 0, 1, 50));

        mockMvc.perform(get("/api/v1/admin/datasets")
                        .param("executionCapability", "backtest_executable").principal(admin()))
                .andExpect(status().isOk());

        ArgumentCaptor<AdminDatasetQuery> captor = ArgumentCaptor.forClass(AdminDatasetQuery.class);
        verify(service).list(captor.capture());
        assertThat(captor.getValue().executionCapability()).isEqualTo("backtest_executable");
    }

    @Test
    void deleteRequiresManagePermissionAndReturnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/v1/admin/datasets/dataset/versions/v1")
                        .param("reason", "登记错误").principal(admin()))
                .andExpect(status().isNoContent());

        verify(permissions).requirePermission("admin", "ADMIN_DATA_MANAGE");
        verify(service).delete("dataset", "v1", "登记错误", "admin");
    }

    @Test
    void updateMetadataPatchesEditableFields() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/datasets/dataset/versions/v1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"A股日线\",\"market\":null,\"frequency\":null}")
                        .principal(admin()))
                .andExpect(status().isOk());

        verify(service).updateMetadata("dataset", "v1",
                new DatasetMetadataUpdateRequest("A股日线", null, null), "admin");
    }

    private static org.springframework.security.authentication.UsernamePasswordAuthenticationToken admin() {
        return new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                new AuthPrincipal("admin", "ses_1"), null, List.of());
    }
}
