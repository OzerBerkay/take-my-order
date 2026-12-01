package com.berkay.identity.service.dataaccess.adapter;

import com.berkay.identity.service.domain.valueobject.UserType;
import com.berkay.identity.service.ports.output.repository.PasswordResetTokenData;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PasswordResetTokenRedisAdapterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private ObjectMapper objectMapper;
    private PasswordResetTokenRedisAdapter adapter;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        adapter = new PasswordResetTokenRedisAdapter(redisTemplate, objectMapper);
    }

    private String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("createToken: onceki tokeni siler, ham tokeni hashleyerek TTL ile Redis'e yazar")
    void createToken_ShouldHashTokenAndReplacePreviousToken() throws Exception {
        UUID userId = UUID.randomUUID();
        String userKey = "pwd_reset:user:CUSTOMER:" + userId;
        when(valueOperations.get(userKey)).thenReturn("oldhash123");

        String rawToken = adapter.createToken(userId, "user@takemyorder.com", UserType.CUSTOMER, Duration.ofMinutes(15));

        assertNotNull(rawToken);
        assertFalse(rawToken.isBlank());
        String expectedHash = sha256Hex(rawToken);
        assertNotEquals(rawToken, expectedHash);

        verify(redisTemplate).delete("pwd_reset:token:CUSTOMER:oldhash123");

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq("pwd_reset:token:CUSTOMER:" + expectedHash), payloadCaptor.capture(), eq(Duration.ofMinutes(15)));
        verify(valueOperations).set(eq(userKey), eq(expectedHash), eq(Duration.ofMinutes(15)));

        PasswordResetTokenData saved = objectMapper.readValue(payloadCaptor.getValue(), PasswordResetTokenData.class);
        assertEquals(userId, saved.getUserId());
        assertEquals("user@takemyorder.com", saved.getEmail());
        assertEquals(UserType.CUSTOMER, saved.getUserType());
    }

    @Test
    @DisplayName("consumeToken: atomik olarak tokeni getirip siler ve user pointer'i temizler")
    void consumeToken_ShouldAtomicallyGetAndDeleteAndCleanUserPointer() throws Exception {
        UUID userId = UUID.randomUUID();
        String rawToken = "secure-raw-token";
        String tokenHash = sha256Hex(rawToken);
        String tokenKey = "pwd_reset:token:MERCHANT:" + tokenHash;
        String userKey = "pwd_reset:user:MERCHANT:" + userId;

        String payload = objectMapper.writeValueAsString(
                PasswordResetTokenData.builder()
                        .userId(userId)
                        .email("merchant@takemyorder.com")
                        .userType(UserType.MERCHANT)
                        .build()
        );

        when(valueOperations.getAndDelete(tokenKey)).thenReturn(payload);
        when(valueOperations.get(userKey)).thenReturn(tokenHash);

        Optional<PasswordResetTokenData> result = adapter.consumeToken(rawToken, UserType.MERCHANT);

        assertTrue(result.isPresent());
        assertEquals(userId, result.get().getUserId());
        assertEquals(UserType.MERCHANT, result.get().getUserType());
        verify(redisTemplate).delete(userKey);
    }

    @Test
    @DisplayName("isRateLimited: cooldown veya saatlik limit doldugunda true doner")
    void isRateLimited_ShouldCheckCooldownAndHourlyCap() throws Exception {
        String email = "customer@takemyorder.com";
        String emailHash = sha256Hex(email);
        String cooldownKey = "pwd_reset:cooldown:CUSTOMER:" + emailHash;
        String hourlyKey = "pwd_reset:hourly:CUSTOMER:" + emailHash;

        when(redisTemplate.hasKey(cooldownKey)).thenReturn(true);
        assertTrue(adapter.isRateLimited(email, UserType.CUSTOMER, 5));

        when(redisTemplate.hasKey(cooldownKey)).thenReturn(false);
        when(valueOperations.get(hourlyKey)).thenReturn("5");
        assertTrue(adapter.isRateLimited(email, UserType.CUSTOMER, 5));

        when(valueOperations.get(hourlyKey)).thenReturn("2");
        assertFalse(adapter.isRateLimited(email, UserType.CUSTOMER, 5));
    }

    @Test
    @DisplayName("recordResetRequest: cooldown yazar ve ilk saatlik istekte 1 saat expire tanimlar")
    void recordResetRequest_ShouldSetCooldownAndHourlyExpiry() throws Exception {
        String email = "merchant@takemyorder.com";
        String emailHash = sha256Hex(email);
        String cooldownKey = "pwd_reset:cooldown:MERCHANT:" + emailHash;
        String hourlyKey = "pwd_reset:hourly:MERCHANT:" + emailHash;

        when(valueOperations.increment(hourlyKey)).thenReturn(1L);

        adapter.recordResetRequest(email, UserType.MERCHANT, Duration.ofSeconds(60));

        verify(valueOperations).set(cooldownKey, "1", Duration.ofSeconds(60));
        verify(redisTemplate).expire(hourlyKey, Duration.ofHours(1));
    }
}
