package com.helix.quant.notification;

import com.helix.quant.strategy.PageInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceTest {
    @Test
    void appliesDefaultPageSizeAndPreservesCursor() {
        NotificationRepository repository = mock(NotificationRepository.class);
        NotificationPage page = new NotificationPage(List.of(), new PageInfo(null, false, 50, 0));
        when(repository.findPage("usr_1", "cursor-1", 50)).thenReturn(page);
        NotificationService service = new NotificationService(repository);

        assertThat(service.list("usr_1", "cursor-1", null)).isSameAs(page);
        verify(repository).findPage("usr_1", "cursor-1", 50);
    }

    @Test
    void rejectsPageSizesOutsideTheOpenApiRange() {
        NotificationService service = new NotificationService(mock(NotificationRepository.class));

        assertThatThrownBy(() -> service.list("usr_1", null, 201))
                .isInstanceOf(NotificationValidationException.class)
                .hasMessage("pageSize 必须在 1 到 200 之间");
    }

    @Test
    void rejectsMissingUserAndNotificationWhenMarkingRead() {
        NotificationRepository repository = mock(NotificationRepository.class);
        NotificationService service = new NotificationService(repository);
        when(repository.markRead("usr_1", "ntf_1")).thenReturn(false);

        assertThatThrownBy(() -> service.markRead("usr_1", "ntf_1"))
                .isInstanceOf(NotificationNotFoundException.class)
                .hasMessage("通知不存在或无权限");
        assertThatThrownBy(() -> service.markRead("", "ntf_1"))
                .isInstanceOf(NotificationValidationException.class)
                .hasMessage("认证主体缺失");
        assertThatThrownBy(() -> service.markRead("usr_1", ""))
                .isInstanceOf(NotificationValidationException.class)
                .hasMessage("通知标识缺失");
    }

    @Test
    void publishInsertsNotificationForUser() {
        NotificationRepository repository = mock(NotificationRepository.class);
        NotificationService service = new NotificationService(repository);

        service.publish("usr_1", "SIMULATOR_ADVANCE_SUCCEEDED", java.util.Map.of("sessionId", "sims_1"));

        verify(repository).insert(org.mockito.ArgumentMatchers.startsWith("ntf_"), eq("usr_1"),
                eq("SIMULATOR_ADVANCE_SUCCEEDED"), eq(java.util.Map.of("sessionId", "sims_1")));
    }
}
