package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DeviceServiceTest {
    @Test
    void listsOnlyDevicesOwnedByAuthenticatedUser() {
        DeviceRepository repository = mock(DeviceRepository.class);
        RegisteredDevice device = new RegisteredDevice("dev_1", "WEB", "install_1", "1.0", null,
                OffsetDateTime.parse("2026-08-15T00:00:00Z"), OffsetDateTime.parse("2026-08-15T00:00:00Z"));
        when(repository.findActiveByUserId("usr_1")).thenReturn(List.of(device));

        assertThat(new DeviceService(repository).list("usr_1")).containsExactly(device);
        verify(repository).findActiveByUserId("usr_1");
    }

    @Test
    void revokesOwnedDeviceButDoesNotWriteWhenDeviceBelongsToAnotherUser() {
        DeviceRepository repository = mock(DeviceRepository.class);
        when(repository.findOwnerId("dev_1")).thenReturn(Optional.of("usr_1"));

        new DeviceService(repository).revoke("usr_1", "dev_1");
        verify(repository).revoke("dev_1");

        when(repository.findOwnerId("dev_2")).thenReturn(Optional.of("usr_2"));
        assertThatThrownBy(() -> new DeviceService(repository).revoke("usr_1", "dev_2"))
                .isInstanceOf(com.helix.quant.entitlement.PermissionDeniedException.class);
        verify(repository, never()).revoke("dev_2");
    }

    @Test
    void rejectsUnknownDeviceForRevocation() {
        DeviceRepository repository = mock(DeviceRepository.class);
        when(repository.findOwnerId("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> new DeviceService(repository).revoke("usr_1", "missing"))
                .isInstanceOf(DeviceNotFoundException.class);
        verify(repository, never()).revoke(anyString());
    }

    @Test
    void hashesPushTokenAndUpsertsNormalizedDeviceMetadata() {
        DeviceRepository repository = mock(DeviceRepository.class);
        RegisteredDevice result = new RegisteredDevice("dev_1", "IOS", "install_1", "1.2.3", "granted",
                OffsetDateTime.parse("2026-08-15T00:00:00Z"), OffsetDateTime.parse("2026-08-15T00:00:00Z"));
        when(repository.upsert(eq("usr_1"), eq("IOS"), eq("install_1"), eq(
                "d5dbae9ee9657cd05e37d60032a766862666441fe237f5a9bfff08832cd95af5"),
                eq("1.2.3"), eq("granted"))).thenReturn(result);

        RegisteredDevice registered = new DeviceService(repository).register("usr_1",
                new DeviceRegistrationRequest("ios", " install_1 ", "push-secret", "1.2.3", "granted"));

        assertThat(registered.deviceId()).isEqualTo("dev_1");
        verify(repository).upsert(eq("usr_1"), eq("IOS"), eq("install_1"), anyString(), eq("1.2.3"), eq("granted"));
    }

    @Test
    void rejectsUnsupportedPlatformBeforeRepositoryMutation() {
        DeviceRepository repository = mock(DeviceRepository.class);

        assertThatThrownBy(() -> new DeviceService(repository).register("usr_1",
                new DeviceRegistrationRequest("CAR", "install_1", null, "1.0", null)))
                .isInstanceOf(DeviceValidationException.class);
        verifyNoInteractions(repository);
    }
}
