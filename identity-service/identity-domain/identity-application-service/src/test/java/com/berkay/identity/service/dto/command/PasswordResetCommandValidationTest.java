package com.berkay.identity.service.dto.command;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordResetCommandValidationTest {

    private static Validator validator;

    @BeforeAll
    static void setUp() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @Test
    @DisplayName("Valid ForgotPasswordCommand passes validation and trims accidental surrounding whitespace")
    void validForgotPasswordCommand_ShouldPass() {
        ForgotPasswordCommand command = ForgotPasswordCommand.builder()
                .email("  customer@takemyorder.com  ")
                .build();

        Set<ConstraintViolation<ForgotPasswordCommand>> violations = validator.validate(command);
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Invalid email or blank email in ForgotPasswordCommand fails validation")
    void invalidForgotPasswordCommand_ShouldFail() {
        ForgotPasswordCommand invalidEmail = ForgotPasswordCommand.builder()
                .email("not-an-email")
                .build();
        assertFalse(validator.validate(invalidEmail).isEmpty());

        ForgotPasswordCommand blankEmail = ForgotPasswordCommand.builder()
                .email("   ")
                .build();
        assertFalse(validator.validate(blankEmail).isEmpty());
    }

    @Test
    @DisplayName("Valid ResetPasswordCommand passes validation")
    void validResetPasswordCommand_ShouldPass() {
        ResetPasswordCommand command = ResetPasswordCommand.builder()
                .token("sample-secure-reset-token")
                .newPassword("StrongPass123!")
                .newPasswordConfirm("StrongPass123!")
                .build();

        Set<ConstraintViolation<ResetPasswordCommand>> violations = validator.validate(command);
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("Weak password or blank token in ResetPasswordCommand fails validation")
    void invalidResetPasswordCommand_ShouldFail() {
        ResetPasswordCommand weakPassword = ResetPasswordCommand.builder()
                .token("sample-secure-reset-token")
                .newPassword("weak")
                .newPasswordConfirm("weak")
                .build();
        assertFalse(validator.validate(weakPassword).isEmpty());

        ResetPasswordCommand blankToken = ResetPasswordCommand.builder()
                .token("")
                .newPassword("StrongPass123!")
                .newPasswordConfirm("StrongPass123!")
                .build();
        assertFalse(validator.validate(blankToken).isEmpty());
    }
}
