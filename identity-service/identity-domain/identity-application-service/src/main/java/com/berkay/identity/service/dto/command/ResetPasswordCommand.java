package com.berkay.identity.service.dto.command;

import com.berkay.identity.service.dto.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor(force = true)
@AllArgsConstructor
public class ResetPasswordCommand {

    @NotBlank(message = "Reset token is required")
    private final String token;

    @ValidPassword
    private final String newPassword;

    @NotBlank(message = "Password confirmation is required")
    private final String newPasswordConfirm;
}
