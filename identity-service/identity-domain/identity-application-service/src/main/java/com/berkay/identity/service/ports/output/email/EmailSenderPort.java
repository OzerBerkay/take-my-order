package com.berkay.identity.service.ports.output.email;

import com.berkay.identity.service.domain.valueobject.UserType;

public interface EmailSenderPort {

    void sendPasswordResetEmail(String toEmail,
                                String firstName,
                                String resetLink,
                                UserType userType,
                                long expirationMinutes);
}
