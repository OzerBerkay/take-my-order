package com.berkay.identity.service;

import com.berkay.identity.service.domain.valueobject.UserType;
import com.berkay.identity.service.dto.command.ForgotPasswordCommand;
import com.berkay.identity.service.dto.command.LoginCommand;
import com.berkay.identity.service.dto.command.PasswordResetResponse;
import com.berkay.identity.service.dto.command.RefreshTokenCommand;
import com.berkay.identity.service.dto.command.ResetPasswordCommand;
import com.berkay.identity.service.dto.command.TokenResponse;
import com.berkay.identity.service.dto.command.UpdatePasswordCommand;
import com.berkay.identity.service.dto.command.ValidateResetTokenResponse;
import com.berkay.identity.service.handler.AuthCommandHandler;
import com.berkay.identity.service.handler.PasswordResetCommandHandler;
import com.berkay.identity.service.handler.UpdatePasswordCommandHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthApplicationServiceImplTest {

    @Mock
    private AuthCommandHandler authCommandHandler;
    @Mock
    private UpdatePasswordCommandHandler updatePasswordCommandHandler;
    @Mock
    private PasswordResetCommandHandler passwordResetCommandHandler;

    @InjectMocks
    private AuthApplicationServiceImpl authApplicationService;

    @Test
    void shouldDelegateExistingAuthOperationsWithoutChanges() {
        LoginCommand loginCommand = LoginCommand.builder().email("a@b.com").password("Pass123!").build();
        RefreshTokenCommand refreshCommand = RefreshTokenCommand.builder().refreshToken("ref").build();
        UpdatePasswordCommand updateCommand = UpdatePasswordCommand.builder()
                .oldPassword("Old123!").newPassword("New123!").newPasswordConfirm("New123!").build();
        TokenResponse tokenResponse = TokenResponse.builder().accessToken("acc").refreshToken("ref").build();

        when(authCommandHandler.login(loginCommand)).thenReturn(tokenResponse);
        when(authCommandHandler.refreshToken(refreshCommand)).thenReturn(tokenResponse);

        assertEquals("acc", authApplicationService.login(loginCommand).getAccessToken());
        assertEquals("ref", authApplicationService.refreshToken(refreshCommand).getRefreshToken());
        authApplicationService.updatePassword(updateCommand);

        verify(updatePasswordCommandHandler).updatePassword(updateCommand);
    }

    @Test
    void shouldDelegatePasswordResetOperations() {
        ForgotPasswordCommand forgotCommand = ForgotPasswordCommand.builder().email("a@b.com").build();
        ResetPasswordCommand resetCommand = ResetPasswordCommand.builder()
                .token("tok").newPassword("NewPass123!").newPasswordConfirm("NewPass123!").build();

        when(passwordResetCommandHandler.requestPasswordReset(forgotCommand, UserType.CUSTOMER))
                .thenReturn(PasswordResetResponse.builder().message("sent").build());
        when(passwordResetCommandHandler.validateResetToken("tok", UserType.MERCHANT))
                .thenReturn(ValidateResetTokenResponse.builder().valid(true).message("ok").build());

        assertEquals("sent", authApplicationService.requestPasswordReset(forgotCommand, UserType.CUSTOMER).getMessage());
        assertTrue(authApplicationService.validateResetToken("tok", UserType.MERCHANT).isValid());
        authApplicationService.resetPassword(resetCommand, UserType.MERCHANT);

        verify(passwordResetCommandHandler).resetPassword(resetCommand, UserType.MERCHANT);
    }
}
