package com.berkay.identity.service.handler;

import com.berkay.identity.service.config.PasswordResetProperties;
import com.berkay.identity.service.domain.entity.User;
import com.berkay.identity.service.domain.exception.IdentityDomainException;
import com.berkay.identity.service.domain.valueobject.AccountStatus;
import com.berkay.identity.service.domain.valueobject.FirstName;
import com.berkay.identity.service.domain.valueobject.UserEmail;
import com.berkay.identity.service.domain.valueobject.UserId;
import com.berkay.identity.service.domain.valueobject.UserType;
import com.berkay.identity.service.dto.command.ForgotPasswordCommand;
import com.berkay.identity.service.dto.command.PasswordResetResponse;
import com.berkay.identity.service.dto.command.ResetPasswordCommand;
import com.berkay.identity.service.dto.command.ValidateResetTokenResponse;
import com.berkay.identity.service.ports.output.email.EmailSenderPort;
import com.berkay.identity.service.ports.output.repository.IdentityProviderPort;
import com.berkay.identity.service.ports.output.repository.PasswordResetTokenData;
import com.berkay.identity.service.ports.output.repository.PasswordResetTokenPort;
import com.berkay.identity.service.ports.output.repository.TokenRevocationPort;
import com.berkay.identity.service.ports.output.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PasswordResetCommandHandlerTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private IdentityProviderPort identityProviderPort;
    @Mock
    private TokenRevocationPort tokenRevocationPort;
    @Mock
    private PasswordResetTokenPort passwordResetTokenPort;
    @Mock
    private EmailSenderPort emailSenderPort;

    private PasswordResetProperties properties;
    private PasswordResetCommandHandler handler;

    @BeforeEach
    void setUp() {
        properties = new PasswordResetProperties();
        properties.setCustomerBaseUrl("http://localhost:4200/");
        properties.setMerchantBaseUrl("http://localhost:4201");
        properties.setResetPath("reset-password");
        properties.setTokenExpirationMinutes(15L);
        properties.setRequestCooldownSeconds(60L);
        properties.setHourlyMaxRequests(5);

        handler = new PasswordResetCommandHandler(
                userRepository,
                identityProviderPort,
                tokenRevocationPort,
                passwordResetTokenPort,
                emailSenderPort,
                properties
        );
    }

    private User buildUser(UUID userId, String email, UserType userType, AccountStatus status) {
        return User.builder()
                .userId(new UserId(userId))
                .externalId("kc-" + userId)
                .email(new UserEmail(email))
                .firstName(new FirstName("Berkay"))
                .userType(userType)
                .status(status)
                .build();
    }

    @Test
    @DisplayName("Customer forgot password: token olusturur, customer URL ile link kurar, mail atar ve cooldown kaydeder")
    void requestPasswordReset_CustomerSuccess() {
        UUID userId = UUID.randomUUID();
        User customer = buildUser(userId, "customer@takemyorder.com", UserType.CUSTOMER, AccountStatus.ACTIVE);

        when(passwordResetTokenPort.isRateLimited("customer@takemyorder.com", UserType.CUSTOMER, 5)).thenReturn(false);
        when(userRepository.findByEmailIgnoreCase("customer@takemyorder.com")).thenReturn(Optional.of(customer));
        when(passwordResetTokenPort.createToken(eq(userId), eq("customer@takemyorder.com"), eq(UserType.CUSTOMER), eq(Duration.ofMinutes(15))))
                .thenReturn("rawToken123");

        PasswordResetResponse response = handler.requestPasswordReset(
                ForgotPasswordCommand.builder().email("  Customer@TakeMyOrder.com ").build(),
                UserType.CUSTOMER
        );

        assertEquals(PasswordResetCommandHandler.GENERIC_FORGOT_PASSWORD_MESSAGE, response.getMessage());
        verify(emailSenderPort).sendPasswordResetEmail(
                "customer@takemyorder.com",
                "Berkay",
                "http://localhost:4200/reset-password?token=rawToken123",
                UserType.CUSTOMER,
                15L
        );
        verify(passwordResetTokenPort).recordResetRequest("customer@takemyorder.com", UserType.CUSTOMER, Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("Merchant forgot password: merchant URL ile link kurar ve MERCHANT tipiyle mail atar")
    void requestPasswordReset_MerchantSuccess() {
        UUID userId = UUID.randomUUID();
        User merchant = buildUser(userId, "merchant@takemyorder.com", UserType.MERCHANT, AccountStatus.ACTIVE);

        when(passwordResetTokenPort.isRateLimited("merchant@takemyorder.com", UserType.MERCHANT, 5)).thenReturn(false);
        when(userRepository.findByEmailIgnoreCase("merchant@takemyorder.com")).thenReturn(Optional.of(merchant));
        when(passwordResetTokenPort.createToken(eq(userId), eq("merchant@takemyorder.com"), eq(UserType.MERCHANT), eq(Duration.ofMinutes(15))))
                .thenReturn("merchToken");

        PasswordResetResponse response = handler.requestPasswordReset(
                ForgotPasswordCommand.builder().email("merchant@takemyorder.com").build(),
                UserType.MERCHANT
        );

        assertEquals(PasswordResetCommandHandler.GENERIC_FORGOT_PASSWORD_MESSAGE, response.getMessage());
        verify(emailSenderPort).sendPasswordResetEmail(
                "merchant@takemyorder.com",
                "Berkay",
                "http://localhost:4201/reset-password?token=merchToken",
                UserType.MERCHANT,
                15L
        );
    }

    @Test
    @DisplayName("Anti-Enumeration: Kayitsiz email geldiginde ayni genel 200 cevabini doner, mail atmaz")
    void requestPasswordReset_UnknownEmail_ShouldReturnGenericWithoutSending() {
        when(passwordResetTokenPort.isRateLimited("unknown@takemyorder.com", UserType.CUSTOMER, 5)).thenReturn(false);
        when(userRepository.findByEmailIgnoreCase("unknown@takemyorder.com")).thenReturn(Optional.empty());

        PasswordResetResponse response = handler.requestPasswordReset(
                ForgotPasswordCommand.builder().email("unknown@takemyorder.com").build(),
                UserType.CUSTOMER
        );

        assertEquals(PasswordResetCommandHandler.GENERIC_FORGOT_PASSWORD_MESSAGE, response.getMessage());
        verify(passwordResetTokenPort, never()).createToken(any(), any(), any(), any());
        verify(emailSenderPort, never()).sendPasswordResetEmail(any(), any(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("Panel izolasyonu: Customer hesabi Merchant endpointine gonderilirse mail atmaz ama genel mesaj doner")
    void requestPasswordReset_PanelMismatch_ShouldNotSendMail() {
        User customer = buildUser(UUID.randomUUID(), "customer@takemyorder.com", UserType.CUSTOMER, AccountStatus.ACTIVE);

        when(passwordResetTokenPort.isRateLimited("customer@takemyorder.com", UserType.MERCHANT, 5)).thenReturn(false);
        when(userRepository.findByEmailIgnoreCase("customer@takemyorder.com")).thenReturn(Optional.of(customer));

        PasswordResetResponse response = handler.requestPasswordReset(
                ForgotPasswordCommand.builder().email("customer@takemyorder.com").build(),
                UserType.MERCHANT
        );

        assertEquals(PasswordResetCommandHandler.GENERIC_FORGOT_PASSWORD_MESSAGE, response.getMessage());
        verify(passwordResetTokenPort, never()).createToken(any(), any(), any(), any());
        verify(emailSenderPort, never()).sendPasswordResetEmail(any(), any(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("Guvenlik: BANNED veya BLOCKED kullaniciya sifirlama maili gonderilmez")
    void requestPasswordReset_BannedOrBlockedUser_ShouldNotSendMail() {
        User banned = buildUser(UUID.randomUUID(), "banned@takemyorder.com", UserType.CUSTOMER, AccountStatus.BANNED);
        when(passwordResetTokenPort.isRateLimited("banned@takemyorder.com", UserType.CUSTOMER, 5)).thenReturn(false);
        when(userRepository.findByEmailIgnoreCase("banned@takemyorder.com")).thenReturn(Optional.of(banned));

        PasswordResetResponse response = handler.requestPasswordReset(
                ForgotPasswordCommand.builder().email("banned@takemyorder.com").build(),
                UserType.CUSTOMER
        );

        assertEquals(PasswordResetCommandHandler.GENERIC_FORGOT_PASSWORD_MESSAGE, response.getMessage());
        verify(emailSenderPort, never()).sendPasswordResetEmail(any(), any(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("Rate Limit: Limit dolduysa DB ve mail katmanina gitmeden genel cevap doner")
    void requestPasswordReset_RateLimited_ShouldReturnGenericWithoutDbOrMail() {
        when(passwordResetTokenPort.isRateLimited("customer@takemyorder.com", UserType.CUSTOMER, 5)).thenReturn(true);

        PasswordResetResponse response = handler.requestPasswordReset(
                ForgotPasswordCommand.builder().email("customer@takemyorder.com").build(),
                UserType.CUSTOMER
        );

        assertEquals(PasswordResetCommandHandler.GENERIC_FORGOT_PASSWORD_MESSAGE, response.getMessage());
        verifyNoInteractions(userRepository);
        verifyNoInteractions(emailSenderPort);
    }

    @Test
    @DisplayName("SMTP Hatasi: Mail gonderimi basarisiz olursa olusturulan token Redis'ten geri silinir")
    void requestPasswordReset_SmtpFailure_ShouldInvalidateTokenAndNotRecordCooldown() {
        UUID userId = UUID.randomUUID();
        User customer = buildUser(userId, "customer@takemyorder.com", UserType.CUSTOMER, AccountStatus.ACTIVE);

        when(passwordResetTokenPort.isRateLimited("customer@takemyorder.com", UserType.CUSTOMER, 5)).thenReturn(false);
        when(userRepository.findByEmailIgnoreCase("customer@takemyorder.com")).thenReturn(Optional.of(customer));
        when(passwordResetTokenPort.createToken(eq(userId), eq("customer@takemyorder.com"), eq(UserType.CUSTOMER), eq(Duration.ofMinutes(15))))
                .thenReturn("rawToken123");
        doThrow(new IllegalStateException("SMTP timeout")).when(emailSenderPort)
                .sendPasswordResetEmail(anyString(), anyString(), anyString(), eq(UserType.CUSTOMER), eq(15L));

        assertThrows(IllegalStateException.class, () -> handler.requestPasswordReset(
                ForgotPasswordCommand.builder().email("customer@takemyorder.com").build(),
                UserType.CUSTOMER
        ));

        verify(passwordResetTokenPort).invalidateToken("rawToken123", UserType.CUSTOMER);
        verify(passwordResetTokenPort, never()).recordResetRequest(any(), any(), any());
    }

    @Test
    @DisplayName("Redis Rate-Limit Yazma Hatasi: Mail basariyla gittiyse uretilen reset linki iptal edilmemelidir")
    void requestPasswordReset_RecordRateLimitFailsAfterEmailSent_ShouldKeepTokenAndReturnGenericResponse() {
        UUID userId = UUID.randomUUID();
        User customer = buildUser(userId, "customer@takemyorder.com", UserType.CUSTOMER, AccountStatus.ACTIVE);

        when(passwordResetTokenPort.isRateLimited("customer@takemyorder.com", UserType.CUSTOMER, 5)).thenReturn(false);
        when(userRepository.findByEmailIgnoreCase("customer@takemyorder.com")).thenReturn(Optional.of(customer));
        when(passwordResetTokenPort.createToken(eq(userId), eq("customer@takemyorder.com"), eq(UserType.CUSTOMER), eq(Duration.ofMinutes(15))))
                .thenReturn("rawTokenKeep");
        doThrow(new RuntimeException("Redis transient error")).when(passwordResetTokenPort)
                .recordResetRequest(anyString(), eq(UserType.CUSTOMER), any());

        PasswordResetResponse response = handler.requestPasswordReset(
                ForgotPasswordCommand.builder().email("customer@takemyorder.com").build(),
                UserType.CUSTOMER
        );

        assertEquals(PasswordResetCommandHandler.GENERIC_FORGOT_PASSWORD_MESSAGE, response.getMessage());
        verify(emailSenderPort).sendPasswordResetEmail(anyString(), anyString(), anyString(), eq(UserType.CUSTOMER), eq(15L));
        verify(passwordResetTokenPort, never()).invalidateToken(anyString(), any());
    }

    @Test
    @DisplayName("Token Dogrulama: Gecerli token ve uygun userType ile valid=true doner")
    void validateResetToken_ValidToken_ShouldReturnTrue() {
        UUID userId = UUID.randomUUID();
        User merchant = buildUser(userId, "merchant@takemyorder.com", UserType.MERCHANT, AccountStatus.ACTIVE);
        PasswordResetTokenData tokenData = PasswordResetTokenData.builder()
                .userId(userId)
                .email("merchant@takemyorder.com")
                .userType(UserType.MERCHANT)
                .build();

        when(passwordResetTokenPort.findValidToken("validToken", UserType.MERCHANT)).thenReturn(Optional.of(tokenData));
        when(userRepository.findById(new UserId(userId))).thenReturn(Optional.of(merchant));

        ValidateResetTokenResponse response = handler.validateResetToken("validToken", UserType.MERCHANT);

        assertTrue(response.isValid());
    }

    @Test
    @DisplayName("Token Dogrulama: Gecersiz veya suresi dolmus token IdentityDomainException firlatir")
    void validateResetToken_InvalidToken_ShouldThrow() {
        when(passwordResetTokenPort.findValidToken("badToken", UserType.CUSTOMER)).thenReturn(Optional.empty());

        IdentityDomainException ex = assertThrows(IdentityDomainException.class,
                () -> handler.validateResetToken("badToken", UserType.CUSTOMER));
        assertEquals("INVALID_RESET_TOKEN", ex.getErrorCode());
    }

    @Test
    @DisplayName("Sifre Sifirlama Basarili: Token tuketilir, Keycloak resetlenir ve tum aktif oturumlar iptal edilir")
    void resetPassword_Success() {
        UUID userId = UUID.randomUUID();
        User customer = buildUser(userId, "customer@takemyorder.com", UserType.CUSTOMER, AccountStatus.ACTIVE);
        PasswordResetTokenData tokenData = PasswordResetTokenData.builder()
                .userId(userId)
                .email("customer@takemyorder.com")
                .userType(UserType.CUSTOMER)
                .build();

        when(passwordResetTokenPort.consumeToken("rawToken123", UserType.CUSTOMER)).thenReturn(Optional.of(tokenData));
        when(userRepository.findById(new UserId(userId))).thenReturn(Optional.of(customer));

        handler.resetPassword(
                ResetPasswordCommand.builder()
                        .token("rawToken123")
                        .newPassword("NewPass123!")
                        .newPasswordConfirm("NewPass123!")
                        .build(),
                UserType.CUSTOMER
        );

        verify(identityProviderPort).resetPassword("kc-" + userId, "NewPass123!");
        verify(passwordResetTokenPort).invalidateAllUserTokens(userId, UserType.CUSTOMER);
        verify(tokenRevocationPort).revokeAllTokens(userId);
    }

    @Test
    @DisplayName("Sifre Eslesmeme: Sifre tekrari uyusmazsa token tuketilmeden once hata firlatilir")
    void resetPassword_Mismatch_ShouldNotConsumeToken() {
        ResetPasswordCommand command = ResetPasswordCommand.builder()
                .token("rawToken123")
                .newPassword("NewPass123!")
                .newPasswordConfirm("DifferentPass123!")
                .build();

        IdentityDomainException ex = assertThrows(IdentityDomainException.class,
                () -> handler.resetPassword(command, UserType.CUSTOMER));

        assertEquals("PASSWORD_MISMATCH", ex.getErrorCode());
        verify(passwordResetTokenPort, never()).consumeToken(any(), any());
        verifyNoInteractions(identityProviderPort);
        verifyNoInteractions(tokenRevocationPort);
    }

    @Test
    @DisplayName("Sifre Sifirlama Hatasi: Yasakli kullanici sifresini sifirlayamaz")
    void resetPassword_BannedUser_ShouldThrowAccountRestricted() {
        UUID userId = UUID.randomUUID();
        User banned = buildUser(userId, "banned@takemyorder.com", UserType.MERCHANT, AccountStatus.BANNED);
        PasswordResetTokenData tokenData = PasswordResetTokenData.builder()
                .userId(userId)
                .email("banned@takemyorder.com")
                .userType(UserType.MERCHANT)
                .build();

        when(passwordResetTokenPort.consumeToken("rawToken123", UserType.MERCHANT)).thenReturn(Optional.of(tokenData));
        when(userRepository.findById(new UserId(userId))).thenReturn(Optional.of(banned));

        IdentityDomainException ex = assertThrows(IdentityDomainException.class,
                () -> handler.resetPassword(
                        ResetPasswordCommand.builder()
                                .token("rawToken123")
                                .newPassword("NewPass123!")
                                .newPasswordConfirm("NewPass123!")
                                .build(),
                        UserType.MERCHANT
                ));

        assertEquals("ACCOUNT_RESTRICTED", ex.getErrorCode());
        verifyNoInteractions(identityProviderPort);
        verifyNoInteractions(tokenRevocationPort);
    }

    @Test
    @DisplayName("Internal kullanici tipi icin forgot/reset password engellenmelidir")
    void unsupportedUserType_ShouldThrow() {
        IdentityDomainException ex = assertThrows(IdentityDomainException.class,
                () -> handler.requestPasswordReset(
                        ForgotPasswordCommand.builder().email("admin@takemyorder.com").build(),
                        UserType.INTERNAL
                ));
        assertEquals("UNSUPPORTED_USER_TYPE", ex.getErrorCode());
    }
}
