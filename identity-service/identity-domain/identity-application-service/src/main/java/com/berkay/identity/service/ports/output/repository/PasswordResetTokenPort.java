package com.berkay.identity.service.ports.output.repository;

import com.berkay.identity.service.domain.valueobject.UserType;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

public interface PasswordResetTokenPort {

    boolean isRateLimited(String normalizedEmail, UserType userType, int maxRequestsPerHour);

    void recordResetRequest(String normalizedEmail, UserType userType, Duration cooldown);

    String createToken(UUID userId, String normalizedEmail, UserType userType, Duration ttl);

    Optional<PasswordResetTokenData> findValidToken(String rawToken, UserType expectedUserType);

    Optional<PasswordResetTokenData> consumeToken(String rawToken, UserType expectedUserType);

    void invalidateToken(String rawToken, UserType userType);

    void invalidateAllUserTokens(UUID userId, UserType userType);
}
