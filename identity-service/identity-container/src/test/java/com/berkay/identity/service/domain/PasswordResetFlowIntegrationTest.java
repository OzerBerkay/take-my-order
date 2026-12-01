package com.berkay.identity.service.domain;

import com.berkay.identity.service.AuthApplicationServiceImpl;
import com.berkay.identity.service.application.exception.handler.IdentityGlobalExceptionHandler;
import com.berkay.identity.service.application.rest.UserAuthController;
import com.berkay.identity.service.application.security.config.SecurityConfig;
import com.berkay.identity.service.application.security.jwt.JwtAuthenticationFilter;
import com.berkay.identity.service.config.PasswordResetProperties;
import com.berkay.identity.service.dataaccess.adapter.PasswordResetTokenRedisAdapter;
import com.berkay.identity.service.dataaccess.adapter.TokenRevocationAdapter;
import com.berkay.identity.service.domain.entity.User;
import com.berkay.identity.service.domain.valueobject.AccountStatus;
import com.berkay.identity.service.domain.valueobject.FirstName;
import com.berkay.identity.service.domain.valueobject.UserEmail;
import com.berkay.identity.service.domain.valueobject.UserId;
import com.berkay.identity.service.domain.valueobject.UserType;
import com.berkay.identity.service.dto.command.ForgotPasswordCommand;
import com.berkay.identity.service.dto.command.RefreshTokenCommand;
import com.berkay.identity.service.dto.command.ResetPasswordCommand;
import com.berkay.identity.service.dto.command.UpdatePasswordCommand;
import com.berkay.identity.service.handler.AuthCommandHandler;
import com.berkay.identity.service.handler.PasswordResetCommandHandler;
import com.berkay.identity.service.handler.UpdatePasswordCommandHandler;
import com.berkay.identity.service.infrastructure.mail.adapter.SmtpEmailSenderAdapter;
import com.berkay.identity.service.ports.input.service.UserApplicationService;
import com.berkay.identity.service.ports.output.repository.IdentityProviderPort;
import com.berkay.identity.service.ports.output.repository.UserRepository;
import com.berkay.identity.service.ports.output.security.SecurityContextPort;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Multi-layer integration test covering HTTP controllers, Spring Security, Bean Validation,
 * GlobalExceptionHandler, PasswordResetCommandHandler, SHA-256 Redis adapter logic,
 * TokenRevocationAdapter, and HTML MIME email generation.
 * External infrastructure (DB/Keycloak/live Redis/live SMTP) is replaced with stateful in-memory
 * and mocked boundary ports.
 */
@ActiveProfiles("test")
@SpringBootTest(
        classes = PasswordResetFlowIntegrationTest.IntegrationConfig.class,
        properties = {
                "identity-service.password-reset.customer-base-url=http://localhost:4200",
                "identity-service.password-reset.merchant-base-url=http://localhost:4201",
                "identity-service.password-reset.reset-path=/reset-password",
                "identity-service.password-reset.token-expiration-minutes=15",
                "identity-service.password-reset.request-cooldown-seconds=60",
                "identity-service.password-reset.hourly-max-requests=5",
                "spring.mail.username=noreply@example.com"
        }
)
@AutoConfigureMockMvc
class PasswordResetFlowIntegrationTest {

    private static final Pattern RESET_LINK_PATTERN = Pattern.compile("https?://[^\"<\\s]+/reset-password\\?token=([^\"<&\\s]+)");

    @SpringBootConfiguration
    @EnableConfigurationProperties(PasswordResetProperties.class)
    @ImportAutoConfiguration({
            PropertyPlaceholderAutoConfiguration.class,
            ConfigurationPropertiesAutoConfiguration.class,
            JacksonAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class,
            ValidationAutoConfiguration.class,
            SecurityAutoConfiguration.class
    })
    @Import({
            UserAuthController.class,
            SecurityConfig.class,
            JwtAuthenticationFilter.class,
            IdentityGlobalExceptionHandler.class,
            AuthApplicationServiceImpl.class,
            AuthCommandHandler.class,
            UpdatePasswordCommandHandler.class,
            PasswordResetCommandHandler.class,
            PasswordResetTokenRedisAdapter.class,
            TokenRevocationAdapter.class,
            SmtpEmailSenderAdapter.class
    })
    static class IntegrationConfig {

        @Bean
        @Primary
        InMemoryRedisState inMemoryRedisState() {
            return new InMemoryRedisState();
        }

        @Bean
        @Primary
        StringRedisTemplate stringRedisTemplate(InMemoryRedisState state) {
            return state.asTemplate();
        }

        @Bean
        @Primary
        CapturingJavaMailSender capturingJavaMailSender() {
            return new CapturingJavaMailSender();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InMemoryRedisState redisState;

    @Autowired
    private CapturingJavaMailSender mailSender;

    @MockBean
    private UserRepository userRepository;

    @MockBean
    private IdentityProviderPort identityProviderPort;

    @MockBean
    private SecurityContextPort securityContextPort;

    @MockBean
    private UserApplicationService userApplicationService;

    @MockBean
    private JwtDecoder jwtDecoder;

    private UUID customerId;
    private UUID merchantId;
    private User customerUser;
    private User merchantUser;

    @BeforeEach
    void setUp() {
        redisState.clear();
        mailSender.reset();
        reset(userRepository, identityProviderPort, securityContextPort, userApplicationService, jwtDecoder);

        customerId = UUID.randomUUID();
        merchantId = UUID.randomUUID();

        customerUser = User.builder()
                .userId(new UserId(customerId))
                .externalId("kc-cust-" + customerId)
                .email(new UserEmail("customer@takemyorder.com"))
                .firstName(new FirstName("Berkay"))
                .userType(UserType.CUSTOMER)
                .status(AccountStatus.ACTIVE)
                .build();

        merchantUser = User.builder()
                .userId(new UserId(merchantId))
                .externalId("kc-merch-" + merchantId)
                .email(new UserEmail("merchant@takemyorder.com"))
                .firstName(new FirstName("Partner"))
                .userType(UserType.MERCHANT)
                .status(AccountStatus.ACTIVE)
                .build();

        when(userRepository.findByEmailIgnoreCase("customer@takemyorder.com")).thenReturn(Optional.of(customerUser));
        when(userRepository.findById(new UserId(customerId))).thenReturn(Optional.of(customerUser));
        when(userRepository.findByEmailIgnoreCase("merchant@takemyorder.com")).thenReturn(Optional.of(merchantUser));
        when(userRepository.findById(new UserId(merchantId))).thenReturn(Optional.of(merchantUser));
    }

    @Test
    @DisplayName("Customer End-to-End: Forgot -> HTML Mail -> Panel Izolasyonu -> Mismatch Tokeni Korumali -> Reset -> Token Reuse & Old Refresh Revoke Engellenmeli")
    void customerEndToEndPasswordResetFlow_ShouldEnforceSecurityIsolationAndRevocation() throws Exception {
        // 1. Forgot Password (Mixed-case + whitespace email)
        mockMvc.perform(post("/auth/password/forgot/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ForgotPasswordCommand.builder()
                                .email("  Customer@TakeMyOrder.com ")
                                .build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").exists());

        assertEquals(1, mailSender.sentMessages.size());
        MimeMessage sentMail = mailSender.sentMessages.get(0);
        assertEquals("Take My Order - Reset Your Password", sentMail.getSubject());
        String html = extractHtmlPart(sentMail);
        String customerToken = extractTokenFromHtml(html, "http://localhost:4200");

        // Verify raw token is NOT stored verbatim in Redis (SHA-256 only)
        assertTrue(redisState.store.keySet().stream().anyMatch(k -> k.startsWith("pwd_reset:token:CUSTOMER:")));
        assertTrue(redisState.store.keySet().stream().noneMatch(k -> k.contains(customerToken)));

        // 2. Cross-Panel Isolation: Customer token MUST fail on Merchant validate endpoint without burning customer token
        mockMvc.perform(get("/auth/password/reset/merchant/validate").param("token", customerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RESET_TOKEN"));

        // 3. Valid Customer token check returns 200 valid=true
        mockMvc.perform(get("/auth/password/reset/customer/validate").param("token", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        // 4. Password mismatch must return 400 PASSWORD_MISMATCH and MUST NOT consume the token
        mockMvc.perform(post("/auth/password/reset/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ResetPasswordCommand.builder()
                                .token(customerToken)
                                .newPassword("StrongPass123!")
                                .newPasswordConfirm("DifferentPass123!")
                                .build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_MISMATCH"));

        mockMvc.perform(get("/auth/password/reset/customer/validate").param("token", customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        // 5. Reset Password succeeds (204), calls Keycloak, revokes Redis tokens
        mockMvc.perform(post("/auth/password/reset/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ResetPasswordCommand.builder()
                                .token(customerToken)
                                .newPassword("NewStrongPass123!")
                                .newPasswordConfirm("NewStrongPass123!")
                                .build())))
                .andExpect(status().isNoContent());

        verify(identityProviderPort).resetPassword("kc-cust-" + customerId, "NewStrongPass123!");
        assertTrue(redisState.store.containsKey("user:" + customerId + ":revoke"));

        // 6. Single-use enforcement: reusing token returns 400 INVALID_RESET_TOKEN
        mockMvc.perform(post("/auth/password/reset/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ResetPasswordCommand.builder()
                                .token(customerToken)
                                .newPassword("AnotherPass123!")
                                .newPasswordConfirm("AnotherPass123!")
                                .build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RESET_TOKEN"));

        // 7. Existing Refresh Token issued BEFORE reset is blocked via /auth/refresh (TokenRevocationAdapter)
        long oldIat = (System.currentTimeMillis() / 1000) - 60;
        String fakeRefreshJwt = buildFakeJwt(customerId, "session-abc", oldIat, "CUSTOMER", "ACTIVE");
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(RefreshTokenCommand.builder()
                                .refreshToken(fakeRefreshJwt)
                                .build())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("ALL_TOKENS_REVOKED"));

        // 8. Existing Access Token issued BEFORE reset is blocked by JwtAuthenticationFilter on protected endpoint
        String fakeAccessJwt = buildFakeJwt(customerId, "session-abc", oldIat, "CUSTOMER", "ACTIVE");
        when(jwtDecoder.decode(fakeAccessJwt)).thenReturn(Jwt.withTokenValue(fakeAccessJwt)
                .header("alg", "none")
                .claim("sub", customerId.toString())
                .issuedAt(Instant.ofEpochSecond(oldIat))
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        mockMvc.perform(put("/auth/password")
                        .header("Authorization", "Bearer " + fakeAccessJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UpdatePasswordCommand.builder()
                                .oldPassword("NewStrongPass123!")
                                .newPassword("AnotherPass123!")
                                .newPasswordConfirm("AnotherPass123!")
                                .build())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_code").value("ALL_TOKENS_REVOKED"));
    }

    @Test
    @DisplayName("Merchant End-to-End & Cooldown & Eski Link Iptali: Partner linki calismali, cooldown icinde tekrar mail atilmamali, yeni talep eski linki gecersiz kilmali")
    void merchantEndToEndFlow_CooldownAndSingleActiveLink_ShouldWorkEndToEnd() throws Exception {
        // 1. First Merchant forgot password request
        mockMvc.perform(post("/auth/password/forgot/merchant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"merchant@takemyorder.com\"}"))
                .andExpect(status().isOk());

        assertEquals(1, mailSender.sentMessages.size());
        MimeMessage firstMail = mailSender.sentMessages.get(0);
        assertEquals("Take My Order Partners - Reset Your Password", firstMail.getSubject());
        String firstToken = extractTokenFromHtml(extractHtmlPart(firstMail), "http://localhost:4201");

        // 2. Immediate retry during cooldown: returns generic 200 OK, NO 2nd email sent
        mockMvc.perform(post("/auth/password/forgot/merchant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"merchant@takemyorder.com\"}"))
                .andExpect(status().isOk());
        assertEquals(1, mailSender.sentMessages.size());

        // 3. Simulate cooldown elapsed -> 2nd request issues a new token & invalidates 1st link
        redisState.removeKeysWithPrefix("pwd_reset:cooldown:MERCHANT:");

        mockMvc.perform(post("/auth/password/forgot/merchant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"merchant@takemyorder.com\"}"))
                .andExpect(status().isOk());
        assertEquals(2, mailSender.sentMessages.size());
        String secondToken = extractTokenFromHtml(extractHtmlPart(mailSender.sentMessages.get(1)), "http://localhost:4201");
        assertNotEquals(firstToken, secondToken);

        // Old link must be invalid now
        mockMvc.perform(get("/auth/password/reset/merchant/validate").param("token", firstToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RESET_TOKEN"));

        // New link completes reset cleanly
        mockMvc.perform(post("/auth/password/reset/merchant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ResetPasswordCommand.builder()
                                .token(secondToken)
                                .newPassword("MerchantNew123!")
                                .newPasswordConfirm("MerchantNew123!")
                                .build())))
                .andExpect(status().isNoContent());

        verify(identityProviderPort).resetPassword("kc-merch-" + merchantId, "MerchantNew123!");
    }

    @Test
    @DisplayName("SMTP Hatasi Rollback & Regresyon Korumasi: Mail hatasinda token silinmeli, PUT /auth/password halen 401 donmeli")
    void smtpFailureRollbackAndAuthSecurityRegression() throws Exception {
        mailSender.failOnSend.set(true);

        mockMvc.perform(post("/auth/password/forgot/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"customer@takemyorder.com\"}"))
                .andExpect(status().isInternalServerError());

        // Token must be rolled back from Redis when SMTP fails
        assertTrue(redisState.store.keySet().stream().noneMatch(k -> k.startsWith("pwd_reset:token:")));

        // Regressions: existing protected and forbidden endpoints stay locked without JWT
        mockMvc.perform(put("/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UpdatePasswordCommand.builder()
                                .oldPassword("OldPass123!")
                                .newPassword("NewPass123!")
                                .newPasswordConfirm("NewPass123!")
                                .build())))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/auth/password/forgot/internal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@takemyorder.com\"}"))
                .andExpect(status().isUnauthorized());
    }

    private String extractTokenFromHtml(String html, String expectedBaseUrl) {
        Matcher matcher = RESET_LINK_PATTERN.matcher(html);
        assertTrue(matcher.find(), "Reset link must exist in email HTML body");
        String fullUrl = matcher.group(0);
        assertTrue(fullUrl.startsWith(expectedBaseUrl + "/reset-password?token="),
                "Reset URL must match panel URL, got: " + fullUrl);
        return matcher.group(1);
    }

    private String extractHtmlPart(MimeMessage message) throws Exception {
        message.saveChanges();
        String html = findHtmlContent(message.getContent());
        assertNotNull(html, "HTML part must exist in email MIME message");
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

    private String buildFakeJwt(UUID internalId, String sid, long iat, String userType, String status) throws Exception {
        String header = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String payloadJson = objectMapper.writeValueAsString(Map.of(
                "sub", internalId.toString(),
                "internal_id", internalId.toString(),
                "sid", sid,
                "iat", iat,
                "exp", (System.currentTimeMillis() / 1000) + 600,
                "user_type", userType,
                "account_status", status
        ));
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".sig";
    }

    static class CapturingJavaMailSender implements JavaMailSender {
        final List<MimeMessage> sentMessages = new ArrayList<>();
        final AtomicBoolean failOnSend = new AtomicBoolean(false);

        void reset() {
            sentMessages.clear();
            failOnSend.set(false);
        }

        @Override
        public MimeMessage createMimeMessage() {
            return new MimeMessage(Session.getInstance(new Properties()));
        }

        @Override
        public MimeMessage createMimeMessage(java.io.InputStream contentStream) {
            try {
                return new MimeMessage(Session.getInstance(new Properties()), contentStream);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public void send(MimeMessage mimeMessage) {
            if (failOnSend.get()) {
                throw new MailSendException("Simulated SMTP outage");
            }
            sentMessages.add(mimeMessage);
        }

        @Override
        public void send(MimeMessage... mimeMessages) {
            for (MimeMessage msg : mimeMessages) {
                send(msg);
            }
        }

        @Override
        public void send(org.springframework.mail.SimpleMailMessage simpleMessage) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void send(org.springframework.mail.SimpleMailMessage... simpleMessages) {
            throw new UnsupportedOperationException();
        }
    }

    static class InMemoryRedisState {
        final Map<String, String> store = new ConcurrentHashMap<>();
        final Map<String, Long> expiresAtMillis = new ConcurrentHashMap<>();

        void clear() {
            store.clear();
            expiresAtMillis.clear();
        }

        void removeKeysWithPrefix(String prefix) {
            store.keySet().removeIf(k -> k.startsWith(prefix));
            expiresAtMillis.keySet().removeIf(k -> k.startsWith(prefix));
        }

        private boolean isExpired(String key) {
            Long exp = expiresAtMillis.get(key);
            if (exp != null && System.currentTimeMillis() > exp) {
                store.remove(key);
                expiresAtMillis.remove(key);
                return true;
            }
            return false;
        }

        @SuppressWarnings("unchecked")
        StringRedisTemplate asTemplate() {
            StringRedisTemplate template = mock(StringRedisTemplate.class);
            ValueOperations<String, String> ops = mock(ValueOperations.class);

            lenient().when(template.opsForValue()).thenReturn(ops);
            lenient().when(template.hasKey(anyString())).thenAnswer(inv -> {
                String k = inv.getArgument(0);
                return !isExpired(k) && store.containsKey(k);
            });
            lenient().when(template.delete(anyString())).thenAnswer(inv -> {
                String k = inv.getArgument(0);
                expiresAtMillis.remove(k);
                return store.remove(k) != null;
            });
            lenient().when(template.expire(anyString(), any(Duration.class))).thenAnswer(inv -> {
                String k = inv.getArgument(0);
                Duration d = inv.getArgument(1);
                if (store.containsKey(k)) {
                    expiresAtMillis.put(k, System.currentTimeMillis() + d.toMillis());
                    return true;
                }
                return false;
            });
            lenient().when(template.getExpire(anyString())).thenAnswer(inv -> {
                String k = inv.getArgument(0);
                if (!store.containsKey(k) || isExpired(k)) return -2L;
                Long exp = expiresAtMillis.get(k);
                return exp == null ? -1L : Math.max(0L, (exp - System.currentTimeMillis()) / 1000);
            });

            lenient().doAnswer(inv -> {
                String k = inv.getArgument(0);
                String v = inv.getArgument(1);
                Duration d = inv.getArgument(2);
                store.put(k, v);
                expiresAtMillis.put(k, System.currentTimeMillis() + d.toMillis());
                return null;
            }).when(ops).set(anyString(), anyString(), any(Duration.class));

            lenient().when(ops.get(anyString())).thenAnswer(inv -> {
                String k = inv.getArgument(0);
                return isExpired(k) ? null : store.get(k);
            });

            lenient().when(ops.getAndDelete(anyString())).thenAnswer(inv -> {
                String k = inv.getArgument(0);
                if (isExpired(k)) return null;
                expiresAtMillis.remove(k);
                return store.remove(k);
            });

            lenient().when(ops.increment(anyString())).thenAnswer(inv -> {
                String k = inv.getArgument(0);
                if (isExpired(k)) store.remove(k);
                long next = Long.parseLong(store.getOrDefault(k, "0")) + 1L;
                store.put(k, String.valueOf(next));
                return next;
            });

            lenient().when(ops.multiGet(anyCollection())).thenAnswer(inv -> {
                Collection<String> keys = inv.getArgument(0);
                List<String> results = new ArrayList<>();
                for (String k : keys) {
                    results.add(isExpired(k) ? null : store.get(k));
                }
                return results;
            });

            return template;
        }
    }
}
