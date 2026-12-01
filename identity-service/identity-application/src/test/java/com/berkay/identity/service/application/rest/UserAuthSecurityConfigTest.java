package com.berkay.identity.service.application.rest;

import com.berkay.identity.service.application.security.config.SecurityConfig;
import com.berkay.identity.service.application.security.jwt.JwtAuthenticationFilter;
import com.berkay.identity.service.domain.valueobject.UserType;
import com.berkay.identity.service.dto.command.ForgotPasswordCommand;
import com.berkay.identity.service.dto.command.PasswordResetResponse;
import com.berkay.identity.service.dto.command.ResetPasswordCommand;
import com.berkay.identity.service.dto.command.UpdatePasswordCommand;
import com.berkay.identity.service.dto.command.ValidateResetTokenResponse;
import com.berkay.identity.service.ports.input.service.AuthApplicationService;
import com.berkay.identity.service.ports.input.service.UserApplicationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UserAuthController.class)
@Import(SecurityConfig.class)
@ContextConfiguration(classes = {UserAuthController.class, SecurityConfig.class})
class UserAuthSecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private UserApplicationService userApplicationService;

    @MockBean
    private AuthApplicationService authApplicationService;

    @SpyBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockBean
    private StringRedisTemplate stringRedisTemplate;

    @Test
    @DisplayName("Regresyon Korumasi: PUT /auth/password JWT olmadan halen 401 Unauthorized donmelidir")
    void authenticatedUpdatePassword_WithoutToken_ShouldReturn401() throws Exception {
        UpdatePasswordCommand command = UpdatePasswordCommand.builder()
                .oldPassword("OldPass123!")
                .newPassword("NewPass123!")
                .newPasswordConfirm("NewPass123!")
                .build();

        mockMvc.perform(put("/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Sifre sifirlama endpointleri Customer ve Merchant icin anonim erisime acik olmalidir")
    void passwordResetEndpoints_WithoutToken_ShouldBePermitted() throws Exception {
        when(authApplicationService.requestPasswordReset(any(ForgotPasswordCommand.class), any(UserType.class)))
                .thenReturn(PasswordResetResponse.builder().message("ok").build());
        when(authApplicationService.validateResetToken(eq("tok"), any(UserType.class)))
                .thenReturn(ValidateResetTokenResponse.builder().valid(true).message("ok").build());

        ForgotPasswordCommand forgotCommand = ForgotPasswordCommand.builder()
                .email("user@takemyorder.com")
                .build();
        ResetPasswordCommand resetCommand = ResetPasswordCommand.builder()
                .token("tok")
                .newPassword("StrongPass123!")
                .newPasswordConfirm("StrongPass123!")
                .build();

        mockMvc.perform(post("/auth/password/forgot/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(forgotCommand)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/auth/password/forgot/merchant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(forgotCommand)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/auth/password/reset/customer/validate").param("token", "tok"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/auth/password/reset/merchant/validate").param("token", "tok"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/auth/password/reset/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(resetCommand)))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/auth/password/reset/merchant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(resetCommand)))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Guvenlik: Internal gibi izin verilmeyen alt yollar anonim erisime acik olmamalidir")
    void internalPasswordResetPath_WithoutToken_ShouldReturn401() throws Exception {
        mockMvc.perform(post("/auth/password/forgot/internal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@takemyorder.com\"}"))
                .andExpect(status().isUnauthorized());
    }
}
