package com.helix.quant.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PrivacyExportServiceTest {
    private static final Instant NOW = Instant.parse("2026-08-16T08:00:00Z");
    private PrivacyExportRepository repository;
    private PrivacyExportDataSource dataSource;
    private PrivacyExportAudit audit;
    private PrivacyExportService service;

    @BeforeEach
    void setUp() {
        repository = mock(PrivacyExportRepository.class);
        dataSource = mock(PrivacyExportDataSource.class);
        audit = mock(PrivacyExportAudit.class);
        service = new PrivacyExportService(repository, dataSource, audit,
                new ObjectMapper().findAndRegisterModules(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void createsAWhitelistedIdentitySecurityExport() throws Exception {
        when(dataSource.load("usr_1", "ses_current")).thenReturn(new PrivacyExportData(
                user(), new MfaStatus(true, OffsetDateTime.parse("2026-08-15T00:00:00Z")),
                List.of(new SessionSummary("ses_current", true,
                        OffsetDateTime.parse("2026-08-16T00:00:00Z"),
                        OffsetDateTime.parse("2026-09-15T00:00:00Z"))),
                List.of(new RegisteredDevice("dev_1", "WEB", "install_1", "1.0", "granted",
                        OffsetDateTime.parse("2026-08-15T00:00:00Z"),
                        OffsetDateTime.parse("2026-08-16T00:00:00Z")))));
        when(repository.save(any(PrivacyExport.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PrivacyExportResponse response = service.request("usr_1", "ses_current");

        assertThat(response.status()).isEqualTo("ready");
        PrivacyExport saved = firstSavedExport();
        JsonNode payload = new ObjectMapper().readTree(saved.payloadJson());
        assertThat(payload.path("scope").asText()).isEqualTo("identity_security_metadata_v1");
        assertThat(payload.path("account").path("email").asText()).isEqualTo("alice@example.com");
        assertThat(payload.findValue("passwordHash")).isNull();
        assertThat(payload.findValue("refreshTokenHash")).isNull();
        assertThat(payload.findValue("secretCiphertext")).isNull();
        assertThat(payload.findValue("pushToken")).isNull();
        verify(audit).requested(eq("usr_1"), eq(saved.id()), eq("identity_security_metadata_v1"));
    }

    @Test
    void consumesAnExportOnlyOnceAndRequiresTheOwner() {
        PrivacyExport export = new PrivacyExport("pex_1", "usr_1", "identity_security_metadata_v1",
                "{\"scope\":\"identity_security_metadata_v1\"}",
                OffsetDateTime.parse("2026-08-16T08:15:00Z"), null,
                OffsetDateTime.parse("2026-08-16T08:00:00Z"));
        when(repository.consumeForDownload("usr_1", "pex_1", OffsetDateTime.parse("2026-08-16T08:00:00Z")))
                .thenReturn(Optional.of(export));

        assertThat(service.download("usr_1", "pex_1").payloadJson()).contains("scope");
        verify(repository).consumeForDownload(eq("usr_1"), eq("pex_1"), any(OffsetDateTime.class));
    }

    @Test
    void rejectsUnknownOrExpiredExportsWithoutReturningPayload() {
        when(repository.consumeForDownload(eq("usr_2"), eq("pex_1"), any(OffsetDateTime.class)))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.download("usr_2", "pex_1"))
                .isInstanceOf(PrivacyExportNotFoundException.class);
    }

    private PrivacyExport firstSavedExport() {
        return verifyAndCapture(repository);
    }

    private PrivacyExport verifyAndCapture(PrivacyExportRepository target) {
        var captor = org.mockito.ArgumentCaptor.forClass(PrivacyExport.class);
        verify(target).save(captor.capture());
        return captor.getValue();
    }

    private static UserRecord user() {
        return new UserRecord("usr_1", "alice@example.com", "password-hash", "active",
                OffsetDateTime.parse("2026-08-01T00:00:00Z"));
    }
}
