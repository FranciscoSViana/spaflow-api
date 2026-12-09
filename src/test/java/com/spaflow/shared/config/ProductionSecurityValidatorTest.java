package com.spaflow.shared.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class ProductionSecurityValidatorTest {

    private static final String OTP_HMAC =
            "spaflow.public-booking.verification.hmac-secret-base64";

    private static final String OTP_OUTBOX =
            "spaflow.public-booking.verification.outbox-key-base64";

    private static final String RATE_LIMIT_HMAC =
            "spaflow.security.rate-limit.hmac-secret-base64";

    private MockEnvironment environment;

    @BeforeEach
    void setUp() {

        environment = new MockEnvironment();

        environment.setActiveProfiles("prod");

        environment

                .withProperty(
                        "spring.datasource.url",
                        "jdbc:postgresql://database.example:5432/spaflow"
                )

                .withProperty(
                        "spring.datasource.username",
                        "spaflow_app"
                )

                .withProperty(
                        "spring.datasource.password",
                        "test-only-database-password"
                )

                .withProperty(
                        "spring.jpa.hibernate.ddl-auto",
                        "validate"
                )

                .withProperty(
                        "spring.jpa.open-in-view",
                        "false"
                )

                .withProperty(
                        "spring.jpa.show-sql",
                        "false"
                )

                .withProperty(
                        "spaflow.security.jwt.issuer",
                        "https://auth.spaflow.example"
                )

                .withProperty(
                        "spaflow.security.jwt.audience",
                        "spaflow-api"
                )

                .withProperty(
                        "spaflow.security.jwt.key-id",
                        "production-key-1"
                )

                .withProperty(
                        "spaflow.security.jwt.private-key-base64",
                        "test-private-key"
                )

                .withProperty(
                        "spaflow.security.jwt.public-key-base64",
                        "test-public-key"
                )

                .withProperty(OTP_HMAC, secret(32, 1))

                .withProperty(OTP_OUTBOX, secret(32, 2))

                .withProperty(RATE_LIMIT_HMAC, secret(32, 3))

                .withProperty(
                        "springdoc.api-docs.enabled",
                        "false"
                )

                .withProperty(
                        "springdoc.swagger-ui.enabled",
                        "false"
                )

                .withProperty(
                        "management.endpoints.web.exposure.include",
                        "health"
                )

                .withProperty(
                        "management.endpoint.health.show-details",
                        "never"
                )

                .withProperty(
                        "management.endpoint.health.show-components",
                        "never"
                )

                .withProperty(
                        "management.endpoints.jmx.exposure.exclude",
                        "*"
                )

                .withProperty(
                        "spring.flyway.enabled",
                        "true"
                )

                .withProperty(
                        "spring.flyway.clean-disabled",
                        "true"
                )

                .withProperty(
                        "spring.flyway.validate-on-migrate",
                        "true"
                )

                .withProperty(
                        "spring.flyway.baseline-on-migrate",
                        "false"
                )

                .withProperty(
                        "spring.flyway.out-of-order",
                        "false"
                )

                .withProperty(
                        "server.error.include-message",
                        "never"
                )

                .withProperty(
                        "server.error.include-binding-errors",
                        "never"
                )

                .withProperty(
                        "server.error.include-stacktrace",
                        "never"
                )

                .withProperty(
                        "server.error.include-exception",
                        "false"
                )

                .withProperty(
                        "spaflow.booking.expiration.enabled",
                        "true"
                )

                .withProperty(
                        "spaflow.security.audit.outbox.scheduler-enabled",
                        "true"
                )

                .withProperty(
                        "spaflow.security.rate-limit.cleanup.enabled",
                        "true"
                )

                .withProperty(
                        "logging.level.root",
                        "INFO"
                )

                .withProperty(
                        "logging.level.com.spaflow",
                        "INFO"
                )

                .withProperty(
                        "logging.level.org.springframework.security",
                        "WARN"
                )

                .withProperty(
                        "logging.level.org.springframework.security.web.csrf",
                        "WARN"
                )

                .withProperty(
                        "logging.level.org.springframework.security.web.FilterChainProxy",
                        "WARN"
                )

                .withProperty(
                        "logging.level.org.hibernate.SQL",
                        "WARN"
                )

                .withProperty(
                        "logging.level.org.hibernate.orm.jdbc.bind",
                        "WARN"
                )

                .withProperty(
                        "logging.level.org.springframework.web",
                        "WARN"
                );
    }

    @Test
    void shouldAcceptValidProductionConfiguration() {

        assertDoesNotThrow(this::validate);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "local-bootstrap",
            "test",
            "dev"
    })
    void shouldRejectIncompatibleProfile(
            String profile
    ) {

        environment.setActiveProfiles("prod", profile);

        assertThrows(
                IllegalStateException.class,
                this::validate
        );
    }

    @Test
    void shouldRejectEnabledBootstrap() {

        reject(
                "SPAFLOW_BOOTSTRAP_ENABLED",
                "true"
        );
    }

    @ParameterizedTest
    @CsvSource({
            "spring.datasource.url,jdbc:h2:mem:test",
            "spring.datasource.username,''",
            "spring.datasource.password,''",
            "spring.jpa.hibernate.ddl-auto,update",
            "spring.jpa.hibernate.ddl-auto,create",
            "spring.jpa.hibernate.ddl-auto,create-drop",
            "spring.jpa.open-in-view,true",
            "spring.jpa.show-sql,true"
    })
    void shouldRejectUnsafeDatabaseConfiguration(
            String property,
            String value
    ) {

        reject(property, value);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://auth.spaflow.example",
            "https://localhost",
            "https://auth.spaflow.local",
            "https://127.0.0.1",
            "invalid-issuer",
            "https://user@auth.spaflow.example",
            "https://auth.spaflow.example?debug=true",
            "https://auth.spaflow.example#fragment"
    })
    void shouldRejectUnsafeJwtIssuer(
            String issuer
    ) {

        reject(
                "spaflow.security.jwt.issuer",
                issuer
        );
    }

    @Test
    void shouldRejectLocalJwtKeyId() {

        reject(
                "spaflow.security.jwt.key-id",
                "spaflow-local-1"
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "spaflow.security.jwt.audience",
            "spaflow.security.jwt.private-key-base64",
            "spaflow.security.jwt.public-key-base64"
    })
    void shouldRejectMissingJwtConfiguration(
            String property
    ) {

        reject(property, "");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OTP_HMAC,
            OTP_OUTBOX,
            RATE_LIMIT_HMAC
    })
    void shouldRejectInvalidBase64Secret(
            String property
    ) {

        reject(property, "invalid-base64!");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OTP_HMAC,
            OTP_OUTBOX,
            RATE_LIMIT_HMAC
    })
    void shouldRejectShortSecret(
            String property
    ) {

        reject(property, secret(16, 5));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OTP_HMAC,
            OTP_OUTBOX,
            RATE_LIMIT_HMAC
    })
    void shouldRejectZeroFilledSecret(
            String property
    ) {

        reject(
                property,
                Base64.getEncoder()
                        .encodeToString(new byte[32])
        );
    }

    @Test
    void shouldRejectOversizedOutboxKey() {

        reject(
                OTP_OUTBOX,
                secret(64, 4)
        );
    }

    @Test
    void shouldAcceptLongerHmacSecrets() {

        environment.setProperty(
                OTP_HMAC,
                secret(64, 4)
        );

        environment.setProperty(
                RATE_LIMIT_HMAC,
                secret(64, 5)
        );

        assertDoesNotThrow(this::validate);
    }

    @Test
    void shouldRejectLegacyOutboxKey() {

        reject(
                OTP_OUTBOX,
                "ZMYSbtiwok89K5aJ1VjL2KsKbb6PvxGRzVBbV4d6zMw="
        );
    }

    @Test
    void shouldRejectSharedOtpAndOutboxSecrets() {

        rejectSharedSecret(
                OTP_HMAC,
                OTP_OUTBOX
        );
    }

    @Test
    void shouldRejectSharedOtpAndRateLimitSecrets() {

        rejectSharedSecret(
                OTP_HMAC,
                RATE_LIMIT_HMAC
        );
    }

    @Test
    void shouldRejectSharedOutboxAndRateLimitSecrets() {

        rejectSharedSecret(
                OTP_OUTBOX,
                RATE_LIMIT_HMAC
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "springdoc.api-docs.enabled",
            "springdoc.swagger-ui.enabled"
    })
    void shouldRejectEnabledDocumentation(
            String property
    ) {

        reject(property, "true");
    }

    @ParameterizedTest
    @CsvSource({
            "management.endpoints.web.exposure.include,*",
            "management.endpoints.web.exposure.include,'health,info'",
            "management.endpoints.web.exposure.include,env",
            "management.endpoint.health.show-details,always",
            "management.endpoint.health.show-components,always",
            "management.endpoints.jmx.exposure.exclude,health"
    })
    void shouldRejectUnsafeActuatorConfiguration(
            String property,
            String value
    ) {

        reject(property, value);
    }

    @ParameterizedTest
    @CsvSource({
            "spring.flyway.enabled,false",
            "spring.flyway.clean-disabled,false",
            "spring.flyway.validate-on-migrate,false",
            "spring.flyway.baseline-on-migrate,true",
            "spring.flyway.out-of-order,true"
    })
    void shouldRejectUnsafeFlywayConfiguration(
            String property,
            String value
    ) {

        reject(property, value);
    }

    @ParameterizedTest
    @CsvSource({
            "server.error.include-message,always",
            "server.error.include-binding-errors,always",
            "server.error.include-stacktrace,always",
            "server.error.include-exception,true"
    })
    void shouldRejectUnsafeErrorExposure(
            String property,
            String value
    ) {

        reject(property, value);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "spaflow.booking.expiration.enabled",
            "spaflow.security.audit.outbox.scheduler-enabled",
            "spaflow.security.rate-limit.cleanup.enabled"
    })
    void shouldRejectDisabledCriticalScheduler(
            String property
    ) {

        reject(property, "false");
    }

    @ParameterizedTest
    @CsvSource({
            "root,DEBUG",
            "com.spaflow,TRACE",
            "org.springframework.security,DEBUG",
            "org.springframework.security.web.csrf,TRACE",
            "org.springframework.security.web.FilterChainProxy,TRACE",
            "org.hibernate.SQL,DEBUG",
            "org.hibernate.orm.jdbc.bind,TRACE",
            "org.springframework.web,DEBUG"
    })
    void shouldRejectVerboseLogging(
            String logger,
            String level
    ) {

        reject(
                "logging.level." + logger,
                level
        );
    }

    @Test
    void shouldNotExposeSecretInValidationError() {

        String sensitiveValue =
                "invalid-sensitive-test-secret!";

        environment.setProperty(
                OTP_HMAC,
                sensitiveValue
        );

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        this::validate
                );

        assertTrue(
                exception.getMessage().contains(OTP_HMAC)
        );

        assertFalse(
                exception.getMessage().contains(sensitiveValue)
        );
    }

    @Test
    void shouldRejectUnresolvedPlaceholder() {

        reject(
                OTP_HMAC,
                "${UNCONFIGURED_TEST_SECRET}"
        );
    }

    private void validate() {

        new ProductionSecurityValidator(
                environment
        ).validate();
    }

    private void reject(
            String property,
            String value
    ) {

        environment.setProperty(property, value);

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        this::validate
                );

        assertTrue(
                exception.getMessage().contains(property),
                exception::getMessage
        );
    }

    private void rejectSharedSecret(
            String first,
            String second
    ) {

        environment.setProperty(
                second,
                environment.getRequiredProperty(first)
        );

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        this::validate
                );

        assertTrue(
                exception.getMessage().contains(first)
        );

        assertTrue(
                exception.getMessage().contains(second)
        );
    }

    private static String secret(
            int length,
            int seed
    ) {

        byte[] bytes = new byte[length];

        for (int index = 0; index < length; index++) {

            bytes[index] = (byte) (seed + index);
        }

        return Base64.getEncoder()
                .encodeToString(bytes);
    }
}
