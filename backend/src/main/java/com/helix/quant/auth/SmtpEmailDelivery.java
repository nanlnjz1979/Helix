package com.helix.quant.auth;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * PasswordResetDelivery 与 EmailVerificationDelivery 的 SMTP 实现（helix.auth.mail.enabled=true 时装配）。
 * 构造时校验必需配置（主机、发件人、基础链接地址，启用鉴权时还需用户名/口令），缺失即抛异常使启动失败；
 * 发送失败统一转 PasswordResetDeliveryUnavailableException；邮件链接中的 token 为一次性凭据，不得落日志。
 */
@Component
@ConditionalOnProperty(name = "helix.auth.mail.enabled", havingValue = "true")
public class SmtpEmailDelivery implements PasswordResetDelivery, EmailVerificationDelivery {
    private final JavaMailSender sender;
    private final String from;
    private final String resetBaseUrl;

    public SmtpEmailDelivery(JavaMailSender sender,
                             @Value("${spring.mail.host:}") String host,
                             @Value("${spring.mail.username:}") String username,
                             @Value("${spring.mail.password:}") String password,
                             @Value("${spring.mail.properties.mail.smtp.auth:true}") boolean smtpAuth,
                             @Value("${helix.auth.mail.from:}") String from,
                             @Value("${helix.auth.mail.reset-base-url:}") String resetBaseUrl) {
        if (host == null || host.isBlank()) throw new IllegalStateException("SMTP 主机未配置");
        if (smtpAuth && (username == null || username.isBlank())) {
            throw new IllegalStateException("SMTP 用户名未配置");
        }
        if (smtpAuth && (password == null || password.isBlank())) {
            throw new IllegalStateException("SMTP 密码未配置");
        }
        if (from == null || from.isBlank()) throw new IllegalStateException("邮件发件人未配置");
        if (resetBaseUrl == null || resetBaseUrl.isBlank()) throw new IllegalStateException("邮件链接基础地址未配置");
        this.sender = sender;
        this.from = from;
        this.resetBaseUrl = trimTrailingSlash(resetBaseUrl);
    }

    @Override
    public void deliver(String email, String token, OffsetDateTime expiresAt) {
        send(email, "Helix 密码重置", "密码重置", "/reset-password?token=" + token, expiresAt);
    }

    @Override
    public void deliverVerification(String email, String token, OffsetDateTime expiresAt) {
        send(email, "Helix 邮箱验证", "邮箱验证", "/verify-email?token=" + token, expiresAt);
    }

    private void send(String email, String subject, String action, String path, OffsetDateTime expiresAt) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(from);
            helper.setTo(email);
            helper.setSubject(subject);
            String link = resetBaseUrl + path;
            helper.setText("您好，\n\n请点击以下链接完成 Helix " + action + "：\n" + link
                    + "\n\n链接有效期至：" + expiresAt + "。\n如果这不是您的操作，请忽略此邮件。", false);
            sender.send(message);
        } catch (MessagingException exception) {
            throw new PasswordResetDeliveryUnavailableException();
        }
    }

    private static String trimTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
