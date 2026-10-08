package com.helix.quant.notification;

import com.helix.quant.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class NotificationControllerTest {
    private MockMvc mockMvc;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = mock(NotificationService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new NotificationController(service))
                .setControllerAdvice(new NotificationExceptionHandler())
                .build();
    }

    @Test
    void listsOnlyTheAuthenticatedUsersNotifications() throws Exception {
        when(service.list("usr_1", "cursor-1", 25)).thenReturn(new NotificationPage(
                List.of(new NotificationItem("ntf_1", "SIMULATOR_ADVANCE_SUCCEEDED",
                        Map.of("tradeDate", "2026-08-15", "valuationComplete", true),
                        OffsetDateTime.parse("2026-08-15T10:00:00Z"), false)),
                new com.helix.quant.strategy.PageInfo("cursor-2", true, 25, 2)));

        mockMvc.perform(get("/api/v1/notifications")
                        .queryParam("cursor", "cursor-1")
                        .queryParam("pageSize", "25")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value("ntf_1"))
                .andExpect(jsonPath("$.items[0].type").value("SIMULATOR_ADVANCE_SUCCEEDED"))
                .andExpect(jsonPath("$.items[0].details.tradeDate").value("2026-08-15"))
                .andExpect(jsonPath("$.items[0].details.valuationComplete").value(true))
                .andExpect(jsonPath("$.items[0].read").value(false))
                .andExpect(jsonPath("$.page.nextCursor").value("cursor-2"));

        verify(service).list(eq("usr_1"), eq("cursor-1"), eq(25));
    }

    @Test
    void marksAnOwnedNotificationReadAndReturnsNoContent() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/ntf_1/read")
                        .principal(new UsernamePasswordAuthenticationToken(
                                new AuthPrincipal("usr_1", "ses_1"), null, List.of())))
                .andExpect(status().isNoContent());

        verify(service).markRead("usr_1", "ntf_1");
    }

    @Test
    void rejectsUnauthenticatedNotificationRequests() throws Exception {
        mockMvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/notifications/ntf_1/read"))
                .andExpect(status().isUnauthorized());
    }
}
