package com.berkay.identity.service.domain;

import com.berkay.identity.service.config.PasswordResetProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ActiveProfiles("test")
@SpringBootTest(classes = PasswordResetConfigBindingTest.TestConfig.class)
class PasswordResetConfigBindingTest {

    @EnableConfigurationProperties(PasswordResetProperties.class)
    static class TestConfig {
    }

    @Autowired
    private PasswordResetProperties passwordResetProperties;

    @Autowired
    private Environment environment;

    @Test
    @DisplayName("application.yml yuklenmeli, mail health check kapali olmali ve gercek mail/domain hardcoded olmamalidir")
    void shouldLoadMailAndPasswordResetConfigFromApplicationYml() {
        assertEquals("false", environment.getProperty("management.health.mail.enabled"));
        assertEquals("smtp.gmail.com", environment.getProperty("spring.mail.host"));
        assertEquals("587", environment.getProperty("spring.mail.port"));
        assertEquals("", environment.getProperty("spring.mail.username"));
        assertEquals("", environment.getProperty("spring.mail.password"));

        assertEquals("http://localhost:4200", passwordResetProperties.getCustomerBaseUrl());
        assertEquals("http://localhost:4201", passwordResetProperties.getMerchantBaseUrl());
        assertEquals("/reset-password", passwordResetProperties.getResetPath());
        assertEquals(15L, passwordResetProperties.getTokenExpirationMinutes());
        assertEquals(60L, passwordResetProperties.getRequestCooldownSeconds());
        assertEquals(5, passwordResetProperties.getHourlyMaxRequests());
    }

    @Test
    @DisplayName("Harici .env dosyasi optional:file:[.properties] ile Spring Mail ve PasswordResetProperties alanlarini doldurmalidir")
    void shouldBindMailAndPortalUrlsFromDotEnvFile(@TempDir Path tempDir) throws Exception {
        Path envFile = tempDir.resolve(".env");
        Files.writeString(envFile, """
                MAIL_USERNAME=noreply@example.com
                MAIL_PASSWORD=testapppassword16
                FRONTEND_CUSTOMER_URL=https://customer.example.com
                FRONTEND_MERCHANT_URL=https://partners.example.com
                """);

        String importPath = "optional:file:" + envFile.toAbsolutePath().toString().replace("\\", "/") + "[.properties]";

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(TestConfig.class)
                .web(WebApplicationType.NONE)
                .profiles("test")
                .properties("spring.config.import=" + importPath)
                .run()) {
            Environment env = context.getEnvironment();
            PasswordResetProperties props = context.getBean(PasswordResetProperties.class);

            assertEquals("noreply@example.com", env.getProperty("spring.mail.username"));
            assertEquals("testapppassword16", env.getProperty("spring.mail.password"));
            assertEquals("https://customer.example.com", props.getCustomerBaseUrl());
            assertEquals("https://partners.example.com", props.getMerchantBaseUrl());
        }
    }
}
