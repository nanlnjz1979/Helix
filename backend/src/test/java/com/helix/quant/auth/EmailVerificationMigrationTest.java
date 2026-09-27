package com.helix.quant.auth;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class EmailVerificationMigrationTest {
    @Test
    void definesEmailVerificationStateAndOneTimeRequestStorage() throws Exception {
        String userMigration = Files.readString(Path.of("src/main/resources/db/migration/V036__email_verification.sql"), StandardCharsets.UTF_8);
        String requestMigration = Files.readString(Path.of("src/main/resources/db/migration/V036__email_verification.sql"), StandardCharsets.UTF_8);

        assertThat(userMigration).contains("email_verified", "email_verified_at");
        assertThat(requestMigration).contains("email_verification_requests", "token_hash", "used_at", "expires_at");
    }
}
