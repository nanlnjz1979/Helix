package com.helix.quant.auth;

import com.helix.quant.entitlement.PermissionDeniedException;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class SessionServiceTest {
    @Test
    void listsOnlyActiveSessionsAndMarksTheCurrentSession() {
        SessionRepository sessions = mock(SessionRepository.class);
        when(sessions.findActiveByUserId(eq("usr_1"), any(OffsetDateTime.class)))
                .thenReturn(List.of(session("ses_current", "usr_1"), session("ses_other", "usr_1")));

        List<SessionSummary> result = new SessionService(sessions).list("usr_1", "ses_current");

        assertThat(result).hasSize(2);
        assertThat(result.get(0).current()).isTrue();
        assertThat(result.get(1).current()).isFalse();
        verify(sessions).findActiveByUserId(eq("usr_1"), any(OffsetDateTime.class));
    }

    @Test
    void revokesAllRefreshSessionsForTheAuthenticatedUser() {
        SessionRepository sessions = mock(SessionRepository.class);

        new SessionService(sessions).revokeAll("usr_1");

        verify(sessions).revokeAllForUser("usr_1", "user_revoked_all");
    }

    @Test
    void revokesOnlyASessionOwnedByTheAuthenticatedUser() {
        SessionRepository sessions = mock(SessionRepository.class);
        when(sessions.findById("ses_1")).thenReturn(Optional.of(session("ses_1", "usr_1")));

        new SessionService(sessions).revoke("usr_1", "ses_1");

        verify(sessions).revoke("ses_1", "user_revoked");
    }

    @Test
    void rejectsAnotherUsersSessionWithoutMutatingIt() {
        SessionRepository sessions = mock(SessionRepository.class);
        when(sessions.findById("ses_2")).thenReturn(Optional.of(session("ses_2", "usr_2")));

        assertThatThrownBy(() -> new SessionService(sessions).revoke("usr_1", "ses_2"))
                .isInstanceOf(PermissionDeniedException.class);
        verify(sessions, never()).revoke(anyString(), anyString());
    }

    private static SessionRecord session(String id, String userId) {
        return new SessionRecord(id, userId, "hash", OffsetDateTime.parse("2026-09-14T00:00:00Z"), null,
                OffsetDateTime.parse("2026-08-15T00:00:00Z"));
    }
}
