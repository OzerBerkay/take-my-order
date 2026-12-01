package com.berkay.identity.service.application.rest;

import com.berkay.identity.service.application.security.config.SecurityConfig;
import com.berkay.identity.service.domain.valueobject.UserType;
import com.berkay.identity.service.dto.command.ForgotPasswordCommand;
import com.berkay.identity.service.dto.command.LoginCommand;
import com.berkay.identity.service.dto.command.PasswordResetResponse;
import com.berkay.identity.service.dto.command.RefreshTokenCommand;
import com.berkay.identity.service.dto.command.ResetPasswordCommand;
import com.berkay.identity.service.dto.command.TokenResponse;
import com.berkay.identity.service.dto.command.ValidateResetTokenResponse;
import com.berkay.identity.service.ports.input.service.AuthApplicationService;
import com.berkay.identity.service.ports.input.service.UserApplicationService;
import com.berkay.identity.service.dto.command.UpdatePasswordCommand;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.context.ContextConfiguration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = UserAuthController.class,
        excludeAutoConfiguration = {SecurityAutoConfiguration.class},
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SecurityConfig.class))
@ContextConfiguration(classes = {UserAuthController.class})
class UserAuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private UserApplicationService userApplicationService;

    @MockBean
    private AuthApplicationService authApplicationService;

    @Test
    @DisplayName("Başarılı Senaryo: Login işlemi başarılı olunca HTTP 200 dönmelidir.")
    void shouldReturn200_WhenLoginIsSuccessful() throws Exception {
        LoginCommand command = LoginCommand.builder()
                .email("customer@takemyorder.com")
                .password("Customer123!")
                .build();

        TokenResponse tokenResponse = TokenResponse.builder()
                .accessToken("access-token-123")
                .refreshToken("refresh-token-123")
                .build();

        when(authApplicationService.login(any(LoginCommand.class))).thenReturn(tokenResponse);

        mockMvc.perform(post("/auth/login/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-token-123"));
    }

    @Test
    @DisplayName("Alternatif Senaryo: Eksik bilgi ile login istendiğinde HTTP 400 dönmelidir.")
    void shouldReturn400_WhenLoginCommandIsInvalid() throws Exception {
        LoginCommand command = LoginCommand.builder()
                .email("customer@takemyorder.com")
                // Şifre boş bırakıldı
                .build();

        mockMvc.perform(post("/auth/login/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Başarılı Senaryo: Refresh Token işlemi başarılı olunca HTTP 200 dönmelidir.")
    void shouldReturn200_WhenRefreshTokenIsSuccessful() throws Exception {
        RefreshTokenCommand command = RefreshTokenCommand.builder()
                .refreshToken("valid-refresh-token")
                .build();

        TokenResponse tokenResponse = TokenResponse.builder()
                .accessToken("new-access-token")
                .refreshToken("new-refresh-token")
                .build();

        when(authApplicationService.refreshToken(any(RefreshTokenCommand.class))).thenReturn(tokenResponse);

        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("new-access-token"))
                .andExpect(jsonPath("$.refreshToken").value("new-refresh-token"));
    }

    @Test
    @DisplayName("Alternatif Senaryo: Eksik bilgi ile refresh token istendiğinde HTTP 400 dönmelidir.")
    void shouldReturn400_WhenRefreshTokenCommandIsInvalid() throws Exception {
        RefreshTokenCommand command = RefreshTokenCommand.builder()
                // refreshToken boş bırakıldı
                .build();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Başarılı Senaryo: Update Password işlemi başarılı olunca HTTP 204 dönmelidir.")
    void shouldReturn204_WhenUpdatePasswordIsSuccessful() throws Exception {
        UpdatePasswordCommand command = UpdatePasswordCommand.builder()
                .oldPassword("Old123!")
                .newPassword("Customer1234!")
                .newPasswordConfirm("Customer1234!")
                .build();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Alternatif Senaryo: Eksik bilgi ile şifre güncelleme istendiğinde HTTP 400 dönmelidir.")
    void shouldReturn400_WhenUpdatePasswordCommandIsInvalid() throws Exception {
        UpdatePasswordCommand command = UpdatePasswordCommand.builder()
                // newPassword boş bırakıldı
                .build();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/auth/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Başarılı Senaryo: Customer forgot password isteği HTTP 200 dönmelidir.")
    void shouldReturn200_WhenCustomerForgotPasswordIsValid() throws Exception {
        ForgotPasswordCommand command = ForgotPasswordCommand.builder()
                .email("customer@takemyorder.com")
                .build();

        when(authApplicationService.requestPasswordReset(any(ForgotPasswordCommand.class), eq(UserType.CUSTOMER)))
                .thenReturn(PasswordResetResponse.builder()
                        .message("If an account exists for this email, a password reset link has been sent.")
                        .build());

        mockMvc.perform(post("/auth/password/forgot/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").exists());

        verify(authApplicationService).requestPasswordReset(any(ForgotPasswordCommand.class), eq(UserType.CUSTOMER));
    }

    @Test
    @DisplayName("Başarılı Senaryo: Merchant forgot password isteği HTTP 200 dönmelidir.")
    void shouldReturn200_WhenMerchantForgotPasswordIsValid() throws Exception {
        ForgotPasswordCommand command = ForgotPasswordCommand.builder()
                .email("merchant@takemyorder.com")
                .build();

        when(authApplicationService.requestPasswordReset(any(ForgotPasswordCommand.class), eq(UserType.MERCHANT)))
                .thenReturn(PasswordResetResponse.builder()
                        .message("If an account exists for this email, a password reset link has been sent.")
                        .build());

        mockMvc.perform(post("/auth/password/forgot/merchant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").exists());

        verify(authApplicationService).requestPasswordReset(any(ForgotPasswordCommand.class), eq(UserType.MERCHANT));
    }

    @Test
    @DisplayName("Alternatif Senaryo: Geçersiz e-posta ile forgot password HTTP 400 dönmelidir.")
    void shouldReturn400_WhenForgotPasswordEmailIsInvalid() throws Exception {
        ForgotPasswordCommand command = ForgotPasswordCommand.builder()
                .email("invalid-email")
                .build();

        mockMvc.perform(post("/auth/password/forgot/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Başarılı Senaryo: Customer ve Merchant reset token doğrulama HTTP 200 dönmelidir.")
    void shouldReturn200_WhenResetTokenValidationSucceeds() throws Exception {
        when(authApplicationService.validateResetToken("tok123", UserType.CUSTOMER))
                .thenReturn(ValidateResetTokenResponse.builder().valid(true).message("Password reset token is valid.").build());
        when(authApplicationService.validateResetToken("tok456", UserType.MERCHANT))
                .thenReturn(ValidateResetTokenResponse.builder().valid(true).message("Password reset token is valid.").build());

        mockMvc.perform(get("/auth/password/reset/customer/validate").param("token", "tok123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        mockMvc.perform(get("/auth/password/reset/merchant/validate").param("token", "tok456"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    @DisplayName("Başarılı Senaryo: Customer ve Merchant şifre sıfırlama HTTP 204 dönmelidir.")
    void shouldReturn204_WhenResetPasswordIsSuccessful() throws Exception {
        ResetPasswordCommand command = ResetPasswordCommand.builder()
                .token("valid-reset-token")
                .newPassword("StrongPass123!")
                .newPasswordConfirm("StrongPass123!")
                .build();

        mockMvc.perform(post("/auth/password/reset/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isNoContent());
        verify(authApplicationService).resetPassword(any(ResetPasswordCommand.class), eq(UserType.CUSTOMER));

        mockMvc.perform(post("/auth/password/reset/merchant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isNoContent());
        verify(authApplicationService).resetPassword(any(ResetPasswordCommand.class), eq(UserType.MERCHANT));
    }

    @Test
    @DisplayName("Alternatif Senaryo: Zayıf şifre ile reset password isteğinde HTTP 400 dönmelidir.")
    void shouldReturn400_WhenResetPasswordIsWeak() throws Exception {
        ResetPasswordCommand command = ResetPasswordCommand.builder()
                .token("valid-reset-token")
                .newPassword("weak")
                .newPasswordConfirm("weak")
                .build();

        mockMvc.perform(post("/auth/password/reset/merchant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(command)))
                .andExpect(status().isBadRequest());
    }
}
