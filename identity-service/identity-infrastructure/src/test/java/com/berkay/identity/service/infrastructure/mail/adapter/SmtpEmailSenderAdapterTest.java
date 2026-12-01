package com.berkay.identity.service.infrastructure.mail.adapter;

import com.berkay.identity.service.domain.valueobject.UserType;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SmtpEmailSenderAdapterTest {

    @Mock
    private JavaMailSender mailSender;

    private SmtpEmailSenderAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new SmtpEmailSenderAdapter(mailSender);
        ReflectionTestUtils.setField(adapter, "fromAddress", "noreply@example.com");
        ReflectionTestUtils.setField(adapter, "customerFromName", "Take My Order");
        ReflectionTestUtils.setField(adapter, "merchantFromName", "Take My Order Partners");
    }

    @Test
    @DisplayName("Customer reset maili HTML icerikle ve XSS-safe isimle gonderilmelidir")
    void sendPasswordResetEmail_Customer_ShouldEscapeHtmlAndSend() throws Exception {
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        adapter.sendPasswordResetEmail(
                "user@example.com",
                "<script>alert(1)</script>",
                "http://localhost:4200/reset-password?token=abc&v=1",
                UserType.CUSTOMER,
                15L
        );

        verify(mailSender).send(mimeMessage);
        assertEquals("Take My Order - Reset Your Password", mimeMessage.getSubject());
        String htmlContent = extractHtmlPart(mimeMessage);
        assertTrue(htmlContent.contains("CUSTOMER ACCOUNT"));
        assertTrue(htmlContent.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertFalse(htmlContent.contains("<script>"));
        assertTrue(htmlContent.contains("http://localhost:4200/reset-password?token=abc&amp;v=1"));
    }

    @Test
    @DisplayName("Merchant reset maili Partner basligi ile gonderilmelidir")
    void sendPasswordResetEmail_Merchant_ShouldUsePartnerBranding() throws Exception {
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        adapter.sendPasswordResetEmail(
                "partner@example.com",
                "Ahmet",
                "https://partners.example.com/reset-password?token=xyz",
                UserType.MERCHANT,
                15L
        );

        verify(mailSender).send(mimeMessage);
        assertEquals("Take My Order Partners - Reset Your Password", mimeMessage.getSubject());
        String htmlContent = extractHtmlPart(mimeMessage);
        assertTrue(htmlContent.contains("PARTNER PORTAL"));
        assertTrue(htmlContent.contains("https://partners.example.com/reset-password?token=xyz"));
    }

    @Test
    @DisplayName("Mail sender hata firlattiginda IllegalStateException firlatmalidir")
    void sendPasswordResetEmail_WhenMailFails_ShouldThrowIllegalStateException() {
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
        doThrow(new MailSendException("SMTP auth failed")).when(mailSender).send(mimeMessage);

        assertThrows(IllegalStateException.class, () -> adapter.sendPasswordResetEmail(
                "user@example.com",
                "Berkay",
                "http://localhost:4200/reset-password?token=abc",
                UserType.CUSTOMER,
                15L
        ));
    }

    private String extractHtmlPart(MimeMessage message) throws Exception {
        message.saveChanges();
        String html = findHtmlContent(message.getContent());
        if (html == null) {
            fail("HTML part not found in MIME message");
        }
        return html;
    }

    private String findHtmlContent(Object content) throws Exception {
        if (content instanceof MimeMultipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                var part = multipart.getBodyPart(i);
                if (part.isMimeType("text/html") || part.getDataHandler().getContentType().toLowerCase().startsWith("text/html")) {
                    return part.getContent().toString();
                }
                String nested = findHtmlContent(part.getContent());
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }
}
