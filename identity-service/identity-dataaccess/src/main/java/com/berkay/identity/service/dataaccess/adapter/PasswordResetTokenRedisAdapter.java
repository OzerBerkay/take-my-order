package com.berkay.identity.service.dataaccess.adapter;

import com.berkay.identity.service.dataaccess.user.exception.IdentityDataaccessException;
import com.berkay.identity.service.domain.valueobject.UserType;
import com.berkay.identity.service.ports.output.repository.PasswordResetTokenData;
import com.berkay.identity.service.ports.output.repository.PasswordResetTokenPort;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class PasswordResetTokenRedisAdapter implements PasswordResetTokenPort {

    private static final String TOKEN_PREFIX = "pwd_reset:token:";
    private static final String USER_PREFIX = "pwd_reset:user:";
    private static final String COOLDOWN_PREFIX = "pwd_reset:cooldown:";
    private static final String HOURLY_PREFIX = "pwd_reset:hourly:";
    private static final int TOKEN_BYTE_LENGTH = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public boolean isRateLimited(String normalizedEmail, UserType userType, int maxRequestsPerHour) {
        String emailHash = sha256Hex(normalizedEmail);
        String cooldownKey = buildCooldownKey(userType, emailHash);
        if (Boolean.TRUE.equals(redisTemplate.hasKey(cooldownKey))) {
            return true;
        }
        String hourlyKey = buildHourlyKey(userType, emailHash);
        String countStr = redisTemplate.opsForValue().get(hourlyKey);
        if (countStr != null && !countStr.isBlank()) {
            try {
                return Integer.parseInt(countStr) >= maxRequestsPerHour;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return false;
    }

    @Override
    public void recordResetRequest(String normalizedEmail, UserType userType, Duration cooldown) {
        String emailHash = sha256Hex(normalizedEmail);
        if (cooldown != null && !cooldown.isZero() && !cooldown.isNegative()) {
            redisTemplate.opsForValue().set(buildCooldownKey(userType, emailHash), "1", cooldown);
        }
        String hourlyKey = buildHourlyKey(userType, emailHash);
        Long count = redisTemplate.opsForValue().increment(hourlyKey);
        if (count != null && count == 1L) {
            redisTemplate.expire(hourlyKey, Duration.ofHours(1));
        } else {
            Long expire = redisTemplate.getExpire(hourlyKey);
            if (expire != null && expire == -1L) {
                redisTemplate.expire(hourlyKey, Duration.ofHours(1));
            }
        }
    }

    @Override
    public String createToken(UUID userId, String normalizedEmail, UserType userType, Duration ttl) {
        String rawToken = generateRawToken();
        String tokenHash = sha256Hex(rawToken);
        String userKey = buildUserKey(userType, userId);

        String previousTokenHash = redisTemplate.opsForValue().get(userKey);
        if (previousTokenHash != null && !previousTokenHash.isBlank()) {
            redisTemplate.delete(buildTokenKey(userType, previousTokenHash));
        }

        PasswordResetTokenData tokenData = PasswordResetTokenData.builder()
                .userId(userId)
                .email(normalizedEmail)
                .userType(userType)
                .build();

        String serializedPayload = serialize(tokenData);
        redisTemplate.opsForValue().set(buildTokenKey(userType, tokenHash), serializedPayload, ttl);
        redisTemplate.opsForValue().set(userKey, tokenHash, ttl);

        return rawToken;
    }

    @Override
    public Optional<PasswordResetTokenData> findValidToken(String rawToken, UserType expectedUserType) {
        if (rawToken == null || rawToken.isBlank() || expectedUserType == null) {
            return Optional.empty();
        }
        String tokenHash = sha256Hex(rawToken);
        String payload = redisTemplate.opsForValue().get(buildTokenKey(expectedUserType, tokenHash));
        return parseIfMatchingUserType(payload, expectedUserType);
    }

    @Override
    public Optional<PasswordResetTokenData> consumeToken(String rawToken, UserType expectedUserType) {
        if (rawToken == null || rawToken.isBlank() || expectedUserType == null) {
            return Optional.empty();
        }
        String tokenHash = sha256Hex(rawToken);
        String payload = redisTemplate.opsForValue().getAndDelete(buildTokenKey(expectedUserType, tokenHash));
        Optional<PasswordResetTokenData> parsed = parseIfMatchingUserType(payload, expectedUserType);
        parsed.ifPresent(data -> removeUserPointerIfMatching(data.getUserId(), expectedUserType, tokenHash));
        return parsed;
    }

    @Override
    public void invalidateToken(String rawToken, UserType userType) {
        if (rawToken == null || rawToken.isBlank() || userType == null) {
            return;
        }
        String tokenHash = sha256Hex(rawToken);
        String tokenKey = buildTokenKey(userType, tokenHash);
        String payload = redisTemplate.opsForValue().getAndDelete(tokenKey);
        parseIfMatchingUserType(payload, userType)
                .ifPresent(data -> removeUserPointerIfMatching(data.getUserId(), userType, tokenHash));
    }

    @Override
    public void invalidateAllUserTokens(UUID userId, UserType userType) {
        if (userId == null || userType == null) {
            return;
        }
        String userKey = buildUserKey(userType, userId);
        String activeTokenHash = redisTemplate.opsForValue().getAndDelete(userKey);
        if (activeTokenHash != null && !activeTokenHash.isBlank()) {
            redisTemplate.delete(buildTokenKey(userType, activeTokenHash));
        }
    }

    private void removeUserPointerIfMatching(UUID userId, UserType userType, String tokenHash) {
        if (userId == null) {
            return;
        }
        String userKey = buildUserKey(userType, userId);
        String activeHash = redisTemplate.opsForValue().get(userKey);
        if (tokenHash.equals(activeHash)) {
            redisTemplate.delete(userKey);
        }
    }

    private Optional<PasswordResetTokenData> parseIfMatchingUserType(String payload, UserType expectedUserType) {
        if (payload == null || payload.isBlank()) {
            return Optional.empty();
        }
        try {
            PasswordResetTokenData data = objectMapper.readValue(payload, PasswordResetTokenData.class);
            if (data.getUserId() == null || !expectedUserType.equals(data.getUserType())) {
                return Optional.empty();
            }
            return Optional.of(data);
        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize password reset token payload from Redis", e);
            return Optional.empty();
        }
    }

    private String serialize(PasswordResetTokenData tokenData) {
        try {
            return objectMapper.writeValueAsString(tokenData);
        } catch (JsonProcessingException e) {
            throw new IdentityDataaccessException("Failed to serialize password reset token payload", e);
        }
    }

    private String generateRawToken() {
        byte[] randomBytes = new byte[TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IdentityDataaccessException("SHA-256 algorithm is not available", e);
        }
    }

    private String buildTokenKey(UserType userType, String tokenHash) {
        return TOKEN_PREFIX + userType.name() + ":" + tokenHash;
    }

    private String buildUserKey(UserType userType, UUID userId) {
        return USER_PREFIX + userType.name() + ":" + userId;
    }

    private String buildCooldownKey(UserType userType, String emailHash) {
        return COOLDOWN_PREFIX + userType.name() + ":" + emailHash;
    }

    private String buildHourlyKey(UserType userType, String emailHash) {
        return HOURLY_PREFIX + userType.name() + ":" + emailHash;
    }
}
