package com.berkay.identity.service.handler;

import com.berkay.identity.service.config.PasswordResetProperties;
import com.berkay.identity.service.domain.entity.User;
import com.berkay.identity.service.domain.exception.IdentityDomainException;
import com.berkay.identity.service.domain.valueobject.AccountStatus;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class PasswordResetCommandHandler {

    static final String GENERIC_FORGOT_PASSWORD_MESSAGE =
            "If an account exists for this email, a password reset link has been sent.";
    static final String INVALID_OR_EXPIRED_TOKEN_MESSAGE =
            "Invalid or expired password reset token.";

    private final UserRepository userRepository;
    private final IdentityProviderPort identityProviderPort;
    private final TokenRevocationPort tokenRevocationPort;
    private final PasswordResetTokenPort passwordResetTokenPort;
    private final EmailSenderPort emailSenderPort;
    private final PasswordResetProperties passwordResetProperties;

    /**
     * Initiates password reset email flow for CUSTOMER or MERCHANT panel without leaking account existence.
     */
    public PasswordResetResponse requestPasswordReset(ForgotPasswordCommand command, UserType targetUserType) {
        validateTargetUserType(targetUserType);
        String normalizedEmail = normalizeEmail(command.getEmail());

        if (passwordResetTokenPort.isRateLimited(normalizedEmail, targetUserType, passwordResetProperties.getHourlyMaxRequests())) {
            log.warn("Password reset rate limit reached for panel: {}", targetUserType);
            return genericForgotResponse();
        }

        Optional<User> userOptional = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (userOptional.isEmpty()) {
            log.warn("Password reset requested for unregistered email in panel: {}", targetUserType);
            return genericForgotResponse();
        }

        User user = userOptional.get();
        if (user.getUserType() != targetUserType) {
            log.warn("Password reset panel mismatch for userId: {}. Requested: {}, Actual: {}",
                    user.getId().getValue(), targetUserType, user.getUserType());
            return genericForgotResponse();
        }

        if (isRestrictedStatus(user.getStatus())) {
            log.warn("Restricted user attempted password reset. userId: {}, status: {}",
                    user.getId().getValue(), user.getStatus());
            return genericForgotResponse();
        }

        Duration tokenTtl = Duration.ofMinutes(passwordResetProperties.getTokenExpirationMinutes());
        String rawToken = passwordResetTokenPort.createToken(
                user.getId().getValue(),
                user.getEmail().getValue(),
                targetUserType,
                tokenTtl
        );

        String resetLink = buildResetLink(rawToken, targetUserType);
        String firstName = user.getFirstName() != null ? user.getFirstName().getValue() : "";

        try {
            emailSenderPort.sendPasswordResetEmail(
                    user.getEmail().getValue(),
                    firstName,
                    resetLink,
                    targetUserType,
                    passwordResetProperties.getTokenExpirationMinutes()
            );
        } catch (RuntimeException ex) {
            passwordResetTokenPort.invalidateToken(rawToken, targetUserType);
            throw ex;
        }

        try {
            passwordResetTokenPort.recordResetRequest(
                    normalizedEmail,
                    targetUserType,
                    Duration.ofSeconds(passwordResetProperties.getRequestCooldownSeconds())
            );
        } catch (RuntimeException ex) {
            log.warn("Failed to record password reset rate-limit state for userId: {}, panel: {} ({})",
                    user.getId().getValue(), targetUserType, ex.getMessage());
        }

        log.info("Password reset email dispatched for userId: {}, panel: {}",
                user.getId().getValue(), targetUserType);

        return genericForgotResponse();
    }

    /**
     * Verifies whether the supplied reset link token is active and eligible for the given panel.
     */
    public ValidateResetTokenResponse validateResetToken(String rawToken, UserType targetUserType) {
        validateTargetUserType(targetUserType);
        if (rawToken == null || rawToken.isBlank()) {
            log.warn("Empty password reset token validation attempt for panel: {}", targetUserType);
            throw new IdentityDomainException("INVALID_RESET_TOKEN", INVALID_OR_EXPIRED_TOKEN_MESSAGE);
        }

        PasswordResetTokenData tokenData = passwordResetTokenPort.findValidToken(rawToken.trim(), targetUserType)
                .orElseThrow(() -> {
                    log.warn("Invalid or expired password reset token validation for panel: {}", targetUserType);
                    return new IdentityDomainException("INVALID_RESET_TOKEN", INVALID_OR_EXPIRED_TOKEN_MESSAGE);
                });

        User user = userRepository.findById(new UserId(tokenData.getUserId()))
                .orElseThrow(() -> {
                    log.warn("Token references non-existent userId: {}", tokenData.getUserId());
                    return new IdentityDomainException("INVALID_RESET_TOKEN", INVALID_OR_EXPIRED_TOKEN_MESSAGE);
                });

        if (user.getUserType() != targetUserType || isRestrictedStatus(user.getStatus())) {
            log.warn("Password reset token no longer eligible. userId: {}, status: {}, panel: {}",
                    user.getId().getValue(), user.getStatus(), targetUserType);
            throw new IdentityDomainException("INVALID_RESET_TOKEN", INVALID_OR_EXPIRED_TOKEN_MESSAGE);
        }

        return ValidateResetTokenResponse.builder()
                .valid(true)
                .message("Password reset token is valid.")
                .build();
    }

    /**
     * Atomically consumes a one-time reset token, updates the password in Keycloak, and revokes all active tokens.
     */
    public void resetPassword(ResetPasswordCommand command, UserType targetUserType) {
        validateTargetUserType(targetUserType);

        if (!command.getNewPassword().equals(command.getNewPasswordConfirm())) {
            log.warn("Password reset failed due to password confirmation mismatch in panel: {}", targetUserType);
            throw new IdentityDomainException("PASSWORD_MISMATCH", "New password and confirmation do not match!");
        }

        PasswordResetTokenData tokenData = passwordResetTokenPort.consumeToken(command.getToken().trim(), targetUserType)
                .orElseThrow(() -> {
                    log.warn("Invalid or expired password reset token used for panel: {}", targetUserType);
                    return new IdentityDomainException("INVALID_RESET_TOKEN", INVALID_OR_EXPIRED_TOKEN_MESSAGE);
                });

        User user = userRepository.findById(new UserId(tokenData.getUserId()))
                .orElseThrow(() -> {
                    log.warn("Consumed reset token references non-existent userId: {}", tokenData.getUserId());
                    return new IdentityDomainException("INVALID_RESET_TOKEN", INVALID_OR_EXPIRED_TOKEN_MESSAGE);
                });

        if (user.getUserType() != targetUserType) {
            log.warn("Password reset panel mismatch on reset. userId: {}, requested: {}, actual: {}",
                    user.getId().getValue(), targetUserType, user.getUserType());
            throw new IdentityDomainException("INVALID_RESET_TOKEN", INVALID_OR_EXPIRED_TOKEN_MESSAGE);
        }

        if (isRestrictedStatus(user.getStatus())) {
            log.warn("Restricted user attempted password reset completion. userId: {}, status: {}",
                    user.getId().getValue(), user.getStatus());
            throw new IdentityDomainException("ACCOUNT_RESTRICTED", "Account is not eligible for password reset.");
        }

        if (user.getExternalId() == null || user.getExternalId().isBlank()) {
            throw new IllegalStateException("External identity id is missing for user: " + user.getId().getValue());
        }

        identityProviderPort.resetPassword(user.getExternalId(), command.getNewPassword());
        passwordResetTokenPort.invalidateAllUserTokens(user.getId().getValue(), targetUserType);
        tokenRevocationPort.revokeAllTokens(user.getId().getValue());

        log.info("Password reset completed successfully for userId: {}, panel: {}",
                user.getId().getValue(), targetUserType);
    }

    private void validateTargetUserType(UserType targetUserType) {
        if (targetUserType != UserType.CUSTOMER && targetUserType != UserType.MERCHANT) {
            throw new IdentityDomainException("UNSUPPORTED_USER_TYPE",
                    "Password reset is only supported for CUSTOMER and MERCHANT accounts.");
        }
    }

    private boolean isRestrictedStatus(AccountStatus status) {
        return status == AccountStatus.BANNED || status == AccountStatus.BLOCKED;
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String buildResetLink(String rawToken, UserType targetUserType) {
        String baseUrl = targetUserType == UserType.MERCHANT
                ? passwordResetProperties.getMerchantBaseUrl()
                : passwordResetProperties.getCustomerBaseUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("Password reset frontend base URL is not configured for panel: " + targetUserType);
        }
        String sanitizedBase = baseUrl.trim();
        if (sanitizedBase.endsWith("/")) {
            sanitizedBase = sanitizedBase.substring(0, sanitizedBase.length() - 1);
        }
        String path = passwordResetProperties.getResetPath();
        String sanitizedPath = (path == null || path.isBlank()) ? "/reset-password" : path.trim();
        if (!sanitizedPath.startsWith("/")) {
            sanitizedPath = "/" + sanitizedPath;
        }
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        return sanitizedBase + sanitizedPath + "?token=" + encodedToken;
    }

    private PasswordResetResponse genericForgotResponse() {
        return PasswordResetResponse.builder()
                .message(GENERIC_FORGOT_PASSWORD_MESSAGE)
                .build();
    }
}
