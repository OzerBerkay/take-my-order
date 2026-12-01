package com.berkay.identity.service.ports.input.service;

import com.berkay.identity.service.domain.valueobject.UserType;
import com.berkay.identity.service.dto.command.ForgotPasswordCommand;
import com.berkay.identity.service.dto.command.LoginCommand;
import com.berkay.identity.service.dto.command.PasswordResetResponse;
import com.berkay.identity.service.dto.command.RefreshTokenCommand;
import com.berkay.identity.service.dto.command.ResetPasswordCommand;
import com.berkay.identity.service.dto.command.UpdatePasswordCommand;
import com.berkay.identity.service.dto.command.TokenResponse;
import com.berkay.identity.service.dto.command.ValidateResetTokenResponse;

public interface AuthApplicationService {
    TokenResponse login(LoginCommand command);
    TokenResponse refreshToken(RefreshTokenCommand command);
    void updatePassword(UpdatePasswordCommand command);
    PasswordResetResponse requestPasswordReset(ForgotPasswordCommand command, UserType targetUserType);
    ValidateResetTokenResponse validateResetToken(String token, UserType targetUserType);
    void resetPassword(ResetPasswordCommand command, UserType targetUserType);
}
