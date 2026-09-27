package com.helix.quant.auth;

import com.helix.quant.entitlement.PermissionDeniedException;
import com.helix.quant.system.AuthorizationExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DeviceControllerTest {
    private MockMvc mockMvc;
    private DeviceService service;

    @BeforeEach
    void setUp() {
        service = mock(DeviceService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new DeviceController(service))
                .setControllerAdvice(new AuthExceptionHandler(), new AuthorizationExceptionHandler())
                .build();
    }

    @Test
    void registersDeviceForAuthenticatedUser() throws Exception {
        when(service.register(eq("usr_1"), any())).thenReturn(new RegisteredDevice("dev_1", "WEB", "install_1",
                "1.0", null, OffsetDateTime.parse("2026-08-15T00:00:00Z"), OffsetDateTime.parse("2026-08-15T00:00:00Z")));

        mockMvc.perform(post("/api/v1/devices").contentType("application/json")
                        .content("{\"platform\":\"WEB\",\"installationId\":\"install_1\",\"appVersion\":\"1.0\"}")
                        .principal(authentication("usr_1")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deviceId").value("dev_1"));
    }

    @Test
    void rejectsMissingAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/devices").contentType("application/json")
                        .content("{\"platform\":\"WEB\",\"installationId\":\"install_1\",\"appVersion\":\"1.0\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_ERROR"));
        verifyNoInteractions(service);
    }

    @Test
    void mapsInvalidDeviceTo422() throws Exception {
        when(service.register(eq("usr_1"), any())).thenThrow(new DeviceValidationException("设备平台不受支持"));

        mockMvc.perform(post("/api/v1/devices").contentType("application/json")
                        .content("{\"platform\":\"CAR\",\"installationId\":\"install_1\",\"appVersion\":\"1.0\"}")
                        .principal(authentication("usr_1")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("DEVICE_REGISTRATION_INVALID"));
    }

    @Test
    void listsAuthenticatedUsersActiveDevices() throws Exception {
        when(service.list("usr_1")).thenReturn(List.of(new RegisteredDevice("dev_1", "WEB", "install_1",
                "1.0", null, OffsetDateTime.parse("2026-08-15T00:00:00Z"),
                OffsetDateTime.parse("2026-08-15T00:00:00Z"))));

        mockMvc.perform(get("/api/v1/devices").principal(authentication("usr_1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].deviceId").value("dev_1"));
    }

    @Test
    void rejectsMissingAuthenticationWhenListingDevices() throws Exception {
        mockMvc.perform(get("/api/v1/devices"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_ERROR"));
        verifyNoInteractions(service);
    }

    @Test
    void revokesAuthenticatedUsersDevice() throws Exception {
        mockMvc.perform(delete("/api/v1/devices/dev_1").principal(authentication("usr_1")))
                .andExpect(status().isNoContent());
        verify(service).revoke("usr_1", "dev_1");
    }

    @Test
    void mapsUnknownDeviceTo404() throws Exception {
        doThrow(new DeviceNotFoundException("dev_missing")).when(service).revoke("usr_1", "dev_missing");

        mockMvc.perform(delete("/api/v1/devices/dev_missing").principal(authentication("usr_1")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEVICE_NOT_FOUND"));
    }

    private static UsernamePasswordAuthenticationToken authentication(String userId) {
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(userId, "ses_1"), null, List.of());
    }
}
