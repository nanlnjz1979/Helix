package com.helix.quant.entitlement;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PermissionCheckerAnyTest {
    @Test
    void passesWhenAnyPermissionGranted() {
        PermissionChecker checker = (userId, permission) -> {
            if (!"B".equals(permission)) {
                throw new PermissionDeniedException(permission);
            }
        };
        assertThatCode(() -> checker.requireAnyPermission("u", "A", "B")).doesNotThrowAnyException();
    }

    @Test
    void throwsWhenNoneGranted() {
        PermissionChecker checker = (userId, permission) -> {
            throw new PermissionDeniedException(permission);
        };
        assertThatThrownBy(() -> checker.requireAnyPermission("u", "A", "B"))
                .isInstanceOf(PermissionDeniedException.class);
    }

    @Test
    void rejectsEmptyPermissionList() {
        PermissionChecker checker = (userId, permission) -> { };
        assertThatThrownBy(() -> checker.requireAnyPermission("u"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
