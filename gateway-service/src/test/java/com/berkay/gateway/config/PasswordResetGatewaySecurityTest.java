package com.berkay.gateway.config;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "IDENTITY_SERVICE_URI=http://127.0.0.1:59999"
)
class PasswordResetGatewaySecurityTest {

    @Autowired
    private WebTestClient webTestClient;

    @MockBean
    private ReactiveJwtDecoder reactiveJwtDecoder;

    @Test
    void shouldPermitPasswordResetEndpointsWithoutJwtAtGateway() {
        webTestClient.post().uri("/auth/password/forgot/customer")
                .exchange()
                .expectStatus().value(status -> Assertions.assertNotEquals(401, status));

        webTestClient.post().uri("/auth/password/forgot/merchant")
                .exchange()
                .expectStatus().value(status -> Assertions.assertNotEquals(401, status));

        webTestClient.get().uri("/auth/password/reset/customer/validate?token=test")
                .exchange()
                .expectStatus().value(status -> Assertions.assertNotEquals(401, status));

        webTestClient.get().uri("/auth/password/reset/merchant/validate?token=test")
                .exchange()
                .expectStatus().value(status -> Assertions.assertNotEquals(401, status));

        webTestClient.post().uri("/auth/password/reset/customer")
                .exchange()
                .expectStatus().value(status -> Assertions.assertNotEquals(401, status));

        webTestClient.post().uri("/auth/password/reset/merchant")
                .exchange()
                .expectStatus().value(status -> Assertions.assertNotEquals(401, status));
    }
}
