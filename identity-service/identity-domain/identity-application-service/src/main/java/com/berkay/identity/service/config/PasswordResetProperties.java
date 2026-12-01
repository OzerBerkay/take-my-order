package com.berkay.identity.service.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "identity-service.password-reset")
public class PasswordResetProperties {
    private String customerBaseUrl = "http://localhost:4200";
    private String merchantBaseUrl = "http://localhost:4201";
    private String resetPath = "/reset-password";
    private long tokenExpirationMinutes = 15L;
    private long requestCooldownSeconds = 60L;
    private int hourlyMaxRequests = 5;
}
