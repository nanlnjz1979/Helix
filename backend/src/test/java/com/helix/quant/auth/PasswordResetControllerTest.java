package com.helix.quant.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PasswordResetControllerTest {
    private MockMvc mockMvc;
    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        service = mock(PasswordResetService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new PasswordResetController(service))
                .setControllerAdvice(new AuthExceptionHandler()).build();
    }

    @Test
    void resetRequestAlwaysReturnsAccepted() throws Exception {
        mockMvc.perform(post("/api/v1/auth/password/reset-request")
                        .remoteAddress("127.0.0.1")
                        .contentType("application/json")
                        .content("{\"email\":\"alice@example.com\"}"))
                .andExpect(status().isAccepted());
        verify(service).requestReset("alice@example.com", "127.0.0.1");
    }

    @Test
    void successfulResetReturnsNoContent() throws Exception {
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content("{\"token\":\"raw-token\",\"newPassword\":\"N7!riverCobalt_2026\"}"))
                .andExpect(status().isNoContent());
        verify(service).resetPassword("raw-token", "N7!riverCobalt_2026");
    }

    @Test
    void weakPasswordMapsToUnprocessableEntity() throws Exception {
        doThrow(new PasswordResetValidationException("密码长度必须为 8-128 位"))
                .when(service).resetPassword(anyString(), anyString());

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content("{\"token\":\"raw-token\",\"newPassword\":\"short\"}"))
                .andExpect(status().isUnprocessableEntity());
    }
}
