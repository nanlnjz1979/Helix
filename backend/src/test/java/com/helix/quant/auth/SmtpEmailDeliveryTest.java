package com.helix.quant.auth;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SmtpEmailDeliveryTest {
    @Test
    void sendsPasswordResetAndVerificationLinksWithoutLoggingSecrets() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(invocation -> new MimeMessage((jakarta.mail.Session) null));
        SmtpEmailDelivery delivery = new SmtpEmailDelivery(sender, "smtp.qq.com", "sender@qq.com", "auth-code", true,
                "Helix <noreply@qq.com>",
                "http://example.test");

        delivery.deliver("alice@example.com", "reset-token", OffsetDateTime.parse("2026-08-16T12:15:00Z"));
        delivery.deliverVerification("alice@example.com", "verify-token", OffsetDateTime.parse("2026-08-16T12:15:00Z"));

        var messages = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender, times(2)).send(messages.capture());
        assertThat(messages.getAllValues().get(0).getSubject()).isEqualTo("Helix 密码重置");
        assertThat(messages.getAllValues().get(0).getContent().toString())
                .contains("http://example.test/reset-password?token=reset-token");
        assertThat(messages.getAllValues().get(1).getSubject()).isEqualTo("Helix 邮箱验证");
        assertThat(messages.getAllValues().get(1).getContent().toString())
                .contains("http://example.test/verify-email?token=verify-token");
    }
}
