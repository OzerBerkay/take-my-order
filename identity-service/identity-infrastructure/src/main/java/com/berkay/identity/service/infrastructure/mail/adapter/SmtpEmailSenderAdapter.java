package com.berkay.identity.service.infrastructure.mail.adapter;

import com.berkay.identity.service.domain.valueobject.UserType;
import com.berkay.identity.service.ports.output.email.EmailSenderPort;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class SmtpEmailSenderAdapter implements EmailSenderPort {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String fromAddress;

    @Value("${identity-service.mail.customer-from-name:Take My Order}")
    private String customerFromName;

    @Value("${identity-service.mail.merchant-from-name:Take My Order Partners}")
    private String merchantFromName;

    @Override
    public void sendPasswordResetEmail(String toEmail,
                                       String firstName,
                                       String resetLink,
                                       UserType userType,
                                       long expirationMinutes) {
        if (fromAddress == null || fromAddress.isBlank()) {
            throw new IllegalStateException("SMTP sender email (spring.mail.username) is not configured.");
        }

        boolean isMerchant = userType == UserType.MERCHANT;
        String senderName = isMerchant ? merchantFromName : customerFromName;
        String subject = isMerchant
                ? "Take My Order Partners - Reset Your Password"
                : "Take My Order - Reset Your Password";

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    message,
                    MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                    StandardCharsets.UTF_8.name()
            );

            helper.setFrom(new InternetAddress(fromAddress, senderName, StandardCharsets.UTF_8.name()));
            helper.setTo(toEmail);
            helper.setSubject(subject);

            String htmlBody = buildHtmlBody(firstName, resetLink, isMerchant, expirationMinutes);
            String plainTextBody = buildPlainTextBody(firstName, resetLink, isMerchant, expirationMinutes);
            helper.setText(plainTextBody, htmlBody);

            mailSender.send(message);
            log.info("Password reset email sent via SMTP for panel: {}", userType);
        } catch (MessagingException | MailException | UnsupportedEncodingException ex) {
            log.error("Failed to send password reset email via SMTP for panel {}: {}", userType, ex.getMessage(), ex);
            throw new IllegalStateException("Failed to dispatch password reset email.", ex);
        }
    }

    private String buildPlainTextBody(String firstName, String resetLink, boolean isMerchant, long expirationMinutes) {
        String greetingName = (firstName == null || firstName.isBlank()) ? "there" : firstName.trim();
        String accountLabel = isMerchant ? "Take My Order Partner (Merchant)" : "Take My Order Customer";
        return String.format(
                "Hi %s,%n%nWe received a request to reset the password for your %s account.%n%n"
                        + "Open the link below to choose a new password (valid for %d minutes, one-time use):%n%s%n%n"
                        + "If you did not request a password reset, you can safely ignore this email.%n",
                greetingName,
                accountLabel,
                expirationMinutes,
                resetLink
        );
    }

    private String buildHtmlBody(String firstName, String resetLink, boolean isMerchant, long expirationMinutes) {
        String greetingName = (firstName == null || firstName.isBlank())
                ? "there"
                : HtmlUtils.htmlEscape(firstName.trim());
        String safeLink = HtmlUtils.htmlEscape(resetLink);
        String portalBadge = isMerchant ? "PARTNER PORTAL" : "CUSTOMER ACCOUNT";
        String brandTitle = isMerchant ? "Take My Order Partners" : "Take My Order";
        String accentColor = isMerchant ? "#0f766e" : "#ea580c";

        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1.0">
                </head>
                <body style="margin:0;padding:0;background-color:#f4f4f5;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#18181b;">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="padding:32px 16px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:560px;background-color:#ffffff;border-radius:12px;overflow:hidden;border:1px solid #e4e4e7;">
                          <tr>
                            <td style="padding:24px 32px;background-color:#111827;color:#ffffff;">
                              <div style="font-size:11px;letter-spacing:1.2px;font-weight:700;color:%s;margin-bottom:6px;">%s</div>
                              <div style="font-size:20px;font-weight:700;">%s</div>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:32px;">
                              <h1 style="margin:0 0 16px;font-size:20px;font-weight:600;color:#111827;">Reset your password</h1>
                              <p style="margin:0 0 16px;font-size:15px;line-height:1.6;color:#3f3f46;">Hi %s,</p>
                              <p style="margin:0 0 24px;font-size:15px;line-height:1.6;color:#3f3f46;">
                                We received a request to reset the password for your account. Click the button below to choose a new password.
                              </p>
                              <table role="presentation" cellspacing="0" cellpadding="0" style="margin:0 0 24px;">
                                <tr>
                                  <td style="border-radius:8px;background-color:%s;">
                                    <a href="%s" target="_blank" style="display:inline-block;padding:12px 24px;font-size:15px;font-weight:600;color:#ffffff;text-decoration:none;">Reset Password</a>
                                  </td>
                                </tr>
                              </table>
                              <p style="margin:0 0 12px;font-size:13px;line-height:1.6;color:#52525b;">
                                This link expires in <strong>%d minutes</strong> and can only be used once. If you did not request a password reset, you can safely ignore this email.
                              </p>
                              <p style="margin:16px 0 0;font-size:12px;line-height:1.5;color:#71717a;word-break:break-all;">
                                If the button does not work, copy and paste this link into your browser:<br>
                                <a href="%s" style="color:%s;">%s</a>
                              </p>
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(
                accentColor,
                portalBadge,
                brandTitle,
                greetingName,
                accentColor,
                safeLink,
                expirationMinutes,
                safeLink,
                accentColor,
                safeLink
        );
    }
}
