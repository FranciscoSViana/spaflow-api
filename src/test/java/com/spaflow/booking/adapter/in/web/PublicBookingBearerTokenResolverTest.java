package com.spaflow.booking.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicBookingBearerTokenResolverTest {

    private static final String TOKEN = "A".repeat(43);

    private final PublicBookingBearerTokenResolver resolver =
            new PublicBookingBearerTokenResolver();

    @Test
    void shouldResolveValidBearerToken() {

        var request = new MockHttpServletRequest();

        request.addHeader(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + TOKEN
        );

        assertThat(resolver.resolve(request))
                .isEqualTo(TOKEN);
    }

    @Test
    void shouldAcceptCaseInsensitiveBearerScheme() {

        var request = new MockHttpServletRequest();

        request.addHeader(
                HttpHeaders.AUTHORIZATION,
                "bearer " + TOKEN
        );

        assertThat(resolver.resolve(request))
                .isEqualTo(TOKEN);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "Bearer",
            "Bearer abc",
            "Bearer header.payload.signature",
            "Basic YWRtaW46cGFzcw==",
            "Bearer invalid+token",
            "Bearer  ",
            " "
    })
    void shouldRejectInvalidAuthorization(
            String authorization
    ) {

        var request = new MockHttpServletRequest();

        if (authorization != null) {

            request.addHeader(
                    HttpHeaders.AUTHORIZATION,
                    authorization
            );
        }

        assertUnauthorized(request);
    }

    @Test
    void shouldRejectMultipleAuthorizationHeaders() {

        var request = new MockHttpServletRequest();

        request.addHeader(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + TOKEN
        );

        request.addHeader(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + TOKEN
        );

        assertUnauthorized(request);
    }

    @Test
    void shouldRejectTokenProvidedOnlyAsQueryParameter() {

        var request = new MockHttpServletRequest();

        request.addParameter(
                "accessToken",
                TOKEN
        );

        assertUnauthorized(request);
    }

    @Test
    void shouldRejectTokenWithInvalidCharacter() {

        var request = new MockHttpServletRequest();

        request.addHeader(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + "A".repeat(42) + "+"
        );

        assertUnauthorized(request);
    }

    private void assertUnauthorized(
            MockHttpServletRequest request
    ) {

        assertThatThrownBy(() ->
                resolver.resolve(request)
        )
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(
                                exception.getStatusCode()
                        ).isEqualTo(
                                HttpStatus.UNAUTHORIZED
                        )
                );
    }
}
