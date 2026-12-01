package com.berkay.identity.service.ports.output.repository;

import com.berkay.identity.service.domain.valueobject.UserType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Getter
@Builder
@NoArgsConstructor(force = true)
@AllArgsConstructor
public class PasswordResetTokenData {
    private final UUID userId;
    private final String email;
    private final UserType userType;
}
