package com.berkay.identity.service.dto.command;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Builder;
import lombok.Getter;

@Getter
public class ForgotPasswordCommand {

    @NotBlank(message = "Email is required")
    @Email(message = "Invalid email format")
    private final String email;

    @Builder
    @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
    public ForgotPasswordCommand(@JsonProperty("email") String email) {
        this.email = email == null ? null : email.trim();
    }
}
