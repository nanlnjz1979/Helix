package com.helix.quant.auth;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.time.OffsetDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 用户展示资料的归一化、格式校验与用户名查重。 */
class ProfileServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final ProfileService service = new ProfileService(users);

    @Test
    void trimsFieldsAndTreatsBlankAsCleared() {
        when(users.findById("usr_1")).thenReturn(Optional.of(user("usr_1", null)));
        when(users.findByUsername("研究员A")).thenReturn(Optional.empty());
        when(users.updateProfile("usr_1", "研究员A", null, "13800000000")).thenReturn(true);

        service.updateProfile("usr_1", new UpdateProfileRequest("  研究员A  ", "   ", " 13800000000 "));

        verify(users).updateProfile("usr_1", "研究员A", null, "13800000000");
    }

    @Test
    void returnsTheRecordReloadedAfterTheUpdate() {
        UserRecord updated = user("usr_1", "研究员A");
        when(users.findById("usr_1")).thenReturn(Optional.of(user("usr_1", null)), Optional.of(updated));
        when(users.findByUsername("研究员A")).thenReturn(Optional.empty());
        when(users.updateProfile("usr_1", "研究员A", null, null)).thenReturn(true);

        UserRecord result = service.updateProfile("usr_1", new UpdateProfileRequest("研究员A", null, null));

        assertThat(result.username()).isEqualTo("研究员A");
    }

    @Test
    void rejectsUsernameShorterThanThreeCharacters() {
        when(users.findById("usr_1")).thenReturn(Optional.of(user("usr_1", null)));

        assertThatThrownBy(() -> service.updateProfile("usr_1", new UpdateProfileRequest("ab", null, null)))
                .isInstanceOf(ProfileValidationException.class)
                .hasMessageContaining("用户名长度");
        verify(users, never()).updateProfile(anyString(), any(), any(), any());
    }

    @Test
    void rejectsUsernameWithIllegalCharacters() {
        when(users.findById("usr_1")).thenReturn(Optional.of(user("usr_1", null)));

        assertThatThrownBy(() -> service.updateProfile("usr_1", new UpdateProfileRequest("研究员 A!", null, null)))
                .isInstanceOf(ProfileValidationException.class)
                .hasMessageContaining("只能包含");
    }

    @Test
    void rejectsInvalidPhoneNumber() {
        when(users.findById("usr_1")).thenReturn(Optional.of(user("usr_1", null)));

        assertThatThrownBy(() -> service.updateProfile("usr_1", new UpdateProfileRequest(null, null, "12345")))
                .isInstanceOf(ProfileValidationException.class)
                .hasMessageContaining("手机号");
    }

    @Test
    void rejectsUsernameTakenByAnotherAccount() {
        when(users.findById("usr_1")).thenReturn(Optional.of(user("usr_1", null)));
        when(users.findByUsername("研究员A")).thenReturn(Optional.of(user("usr_other", "研究员A")));

        assertThatThrownBy(() -> service.updateProfile("usr_1", new UpdateProfileRequest("研究员A", null, null)))
                .isInstanceOf(UsernameAlreadyExistsException.class)
                .hasMessageContaining("已被占用");
        verify(users, never()).updateProfile(anyString(), any(), any(), any());
    }

    @Test
    void allowsKeepingYourOwnUsername() {
        when(users.findById("usr_1")).thenReturn(Optional.of(user("usr_1", "研究员A")));
        when(users.findByUsername("研究员A")).thenReturn(Optional.of(user("usr_1", "研究员A")));
        when(users.updateProfile("usr_1", "研究员A", null, null)).thenReturn(true);

        service.updateProfile("usr_1", new UpdateProfileRequest("研究员A", null, null));

        verify(users).updateProfile("usr_1", "研究员A", null, null);
    }

    @Test
    void mapsConcurrentUniqueIndexConflictToUsernameTaken() {
        when(users.findById("usr_1")).thenReturn(Optional.of(user("usr_1", null)));
        when(users.findByUsername("研究员A")).thenReturn(Optional.empty());
        when(users.updateProfile("usr_1", "研究员A", null, null))
                .thenThrow(new DuplicateKeyException("uq_users_username"));

        assertThatThrownBy(() -> service.updateProfile("usr_1", new UpdateProfileRequest("研究员A", null, null)))
                .isInstanceOf(UsernameAlreadyExistsException.class);
    }

    private static UserRecord user(String id, String username) {
        return new UserRecord(id, id + "@example.com", "hashed-value", "active",
                false, true, null, OffsetDateTime.parse("2026-08-16T00:00:00Z"),
                username, null, null);
    }
}
