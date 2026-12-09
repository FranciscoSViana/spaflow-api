package com.spaflow.shared.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CorsOriginPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "http://localhost:4200",
            "http://127.0.0.1:4200",
            "http://[::1]:4200",
            "https://app.spaflow.example"
    })
    void shouldAcceptValidDevelopmentOrigin(
            String origin
    ) {

        assertEquals(
                List.of(origin),
                CorsOriginPolicy.validate(origin, false)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://app.spaflow.example",
            "https://admin.spaflow.example",
            "https://app.spaflow.example:8443"
    })
    void shouldAcceptExplicitHttpsProductionOrigin(
            String origin
    ) {

        assertEquals(
                List.of(origin),
                CorsOriginPolicy.validate(origin, true)
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "*",
            "https://*.spaflow.example",
            "http://app.spaflow.example",
            "http://localhost:4200",
            "https://localhost",
            "https://127.0.0.1",
            "https://[::1]",
            "https://app.local",
            "https://app.spaflow.example/",
            "https://app.spaflow.example/login",
            "https://app.spaflow.example?debug=true",
            "https://app.spaflow.example#fragment",
            "https://user@app.spaflow.example",
            "https://app.spaflow.example:0",
            "https://app.spaflow.example:65536",
            "javascript:alert(1)",
            "null",
            "https://app.spaflow.example,",
            "https://app.spaflow.example,*"
    })
    void shouldRejectUnsafeProductionOrigin(
            String origin
    ) {

        assertThrows(
                IllegalStateException.class,
                () -> CorsOriginPolicy.validate(
                        origin,
                        true
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "*",
            "http://external.example",
            "https://*.example",
            "http://localhost:4200/path"
    })
    void shouldRejectUnsafeDevelopmentOrigin(
            String origin
    ) {

        assertThrows(
                IllegalStateException.class,
                () -> CorsOriginPolicy.validate(
                        origin,
                        false
                )
        );
    }

    @Test
    void shouldAcceptMultipleExplicitOrigins() {

        assertEquals(
                List.of(
                        "https://app.spaflow.example",
                        "https://admin.spaflow.example"
                ),
                CorsOriginPolicy.validate(
                        "https://app.spaflow.example,"
                                + "https://admin.spaflow.example",
                        true
                )
        );
    }

    @Test
    void shouldTrimAndDeduplicateOrigins() {

        assertEquals(
                List.of(
                        "https://app.spaflow.example"
                ),
                CorsOriginPolicy.validate(
                        " https://app.spaflow.example ,"
                                + "https://app.spaflow.example ",
                        true
                )
        );
    }

    @Test
    void shouldRejectTooManyOrigins() {

        String origins = String.join(
                ",",
                java.util.Collections.nCopies(
                        21,
                        "https://app.spaflow.example"
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> CorsOriginPolicy.validate(
                        origins,
                        true
                )
        );
    }

    @Test
    void shouldRejectOversizedOrigin() {

        String origin =
                "https://" + "a".repeat(513) + ".example";

        assertThrows(
                IllegalStateException.class,
                () -> CorsOriginPolicy.validate(
                        origin,
                        true
                )
        );
    }

    @Test
    void shouldNotExposeCredentialsInError() {

        String origin =
                "https://user:secret@example.com";

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> CorsOriginPolicy.validate(
                                origin,
                                true
                        )
                );

        assertFalse(
                exception.getMessage().contains("secret")
        );
    }
}
