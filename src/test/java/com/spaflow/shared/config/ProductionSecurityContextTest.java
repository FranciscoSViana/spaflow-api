package com.spaflow.shared.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ProductionSecurityContextTest {

    private static final String VALIDATION_BEAN =
            "productionSecurityValidation";

    private static final String PROBE_BEAN =
            "productionStartupProbe";

    private static final AtomicInteger
            PROBE_INITIALIZATIONS =
            new AtomicInteger();

    @ParameterizedTest
    @ValueSource(strings = {
            "prod",
            "production"
    })
    void shouldInitializeSecureProductionContext(
            String profile
    ) {

        try (
                var context = createContext(
                        validProperties(),
                        profile
                )
        ) {

            context.refresh();

            assertTrue(context.isActive());

            assertTrue(
                    context.containsBean(
                            VALIDATION_BEAN
                    )
            );

            assertTrue(
                    context.containsBean(PROBE_BEAN)
            );

            assertEquals(
                    1,
                    PROBE_INITIALIZATIONS.get()
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "test",
            "dev"
    })
    void shouldNotActivateProductionValidator(
            String profile
    ) {

        try (
                var context = createContext(
                        Map.of(),
                        profile
                )
        ) {

            context.refresh();

            assertTrue(context.isActive());

            assertFalse(
                    context.containsBean(
                            VALIDATION_BEAN
                    )
            );

            assertEquals(
                    1,
                    PROBE_INITIALIZATIONS.get()
            );
        }
    }

    @Test
    void shouldNotActivateWithoutProductionProfile() {

        try (
                var context = createContext(
                        Map.of()
                )
        ) {

            context.refresh();

            assertFalse(
                    context.containsBean(
                            VALIDATION_BEAN
                    )
            );

            assertEquals(
                    1,
                    PROBE_INITIALIZATIONS.get()
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "local-bootstrap",
            "test",
            "dev"
    })
    void shouldRejectIncompatibleProfiles(
            String incompatibleProfile
    ) {

        assertStartupRejected(
                validProperties(),
                "Perfil incompatível",
                "prod",
                incompatibleProfile
        );
    }

    @ParameterizedTest
    @CsvSource({
            "spring.datasource.url,jdbc:h2:mem:unsafe",
            "spring.jpa.hibernate.ddl-auto,update",
            "spring.jpa.open-in-view,true",
            "spring.jpa.show-sql,true",
            "spring.flyway.enabled,false",
            "spring.flyway.clean-disabled,false",
            "spring.flyway.validate-on-migrate,false",
            "spring.flyway.baseline-on-migrate,true",
            "spring.flyway.out-of-order,true",
            "springdoc.api-docs.enabled,true",
            "springdoc.swagger-ui.enabled,true",
            "management.endpoints.web.exposure.include,*",
            "management.endpoint.health.show-details,always",
            "management.endpoint.health.show-components,always",
            "server.error.include-message,always",
            "server.error.include-stacktrace,always",
            "server.error.include-exception,true",
            "logging.level.org.springframework.security,TRACE",
            "spaflow.security.jwt.issuer,http://localhost",
            "spaflow.security.jwt.key-id,spaflow-local-1",
            "SPAFLOW_BOOTSTRAP_ENABLED,true"
    })
    void shouldRejectUnsafeProductionProperties(
            String property,
            String value
    ) {

        Map<String, Object> properties =
                validProperties();

        properties.put(property, value);

        assertStartupRejected(
                properties,
                property,
                "prod"
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "*",
            "https://*.example.com",
            "http://localhost:4200",
            "https://localhost",
            "http://app.spaflow.example",
            "https://app.spaflow.example/path",
            "null"
    })
    void shouldRejectUnsafeCorsAtStartup(
            String origin
    ) {

        Map<String, Object> properties =
                validProperties();

        properties.put(
                HttpSecurityPolicy.CORS_ORIGINS_PROPERTY,
                origin
        );

        assertStartupRejected(
                properties,
                "CORS",
                "prod"
        );
    }

    @Test
    void shouldRejectMissingCorsConfiguration() {

        Map<String, Object> properties =
                validProperties();

        properties.remove(
                HttpSecurityPolicy.CORS_ORIGINS_PROPERTY
        );

        assertStartupRejected(
                properties,
                "CORS",
                "prod"
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "spaflow.public-booking.verification.hmac-secret-base64",
            "spaflow.public-booking.verification.outbox-key-base64",
            "spaflow.security.rate-limit.hmac-secret-base64"
    })
    void shouldRejectMissingSecuritySecrets(
            String property
    ) {

        Map<String, Object> properties =
                validProperties();

        properties.remove(property);

        assertStartupRejected(
                properties,
                property,
                "prod"
        );
    }

    @Test
    void shouldRejectSharedSecuritySecrets() {

        Map<String, Object> properties =
                validProperties();

        properties.put(
                "spaflow.security.rate-limit.hmac-secret-base64",
                properties.get(
                        "spaflow.public-booking.verification.hmac-secret-base64"
                )
        );

        assertStartupRejected(
                properties,
                "spaflow.security.rate-limit.hmac-secret-base64",
                "prod"
        );
    }

    @Test
    void shouldRejectMissingDatabasePassword() {

        Map<String, Object> properties =
                validProperties();

        properties.remove(
                "spring.datasource.password"
        );

        assertStartupRejected(
                properties,
                "spring.datasource.password",
                "prod"
        );
    }

    @Test
    void shouldRejectMissingJwtPrivateKey() {

        Map<String, Object> properties =
                validProperties();

        properties.remove(
                "spaflow.security.jwt.private-key-base64"
        );

        assertStartupRejected(
                properties,
                "spaflow.security.jwt.private-key-base64",
                "prod"
        );
    }

    @Test
    void shouldRejectMissingJwtPublicKey() {

        Map<String, Object> properties =
                validProperties();

        properties.remove(
                "spaflow.security.jwt.public-key-base64"
        );

        assertStartupRejected(
                properties,
                "spaflow.security.jwt.public-key-base64",
                "prod"
        );
    }

    @Test
    void shouldNotExposeInvalidSecretInException() {

        String invalidSecret =
                "invalid-sensitive-test-value!";

        Map<String, Object> properties =
                validProperties();

        properties.put(
                "spaflow.security.rate-limit.hmac-secret-base64",
                invalidSecret
        );

        try (
                var context = createContext(
                        properties,
                        "prod"
                )
        ) {

            RuntimeException exception =
                    assertThrows(
                            RuntimeException.class,
                            context::refresh
                    );

            assertFalse(
                    exceptionMessages(exception)
                            .contains(invalidSecret)
            );

            assertEquals(
                    0,
                    PROBE_INITIALIZATIONS.get()
            );
        }
    }

    private void assertStartupRejected(
            Map<String, Object> properties,
            String expectedMessage,
            String... profiles
    ) {

        try (
                var context = createContext(
                        properties,
                        profiles
                )
        ) {

            RuntimeException exception =
                    assertThrows(
                            RuntimeException.class,
                            context::refresh
                    );

            String messages =
                    exceptionMessages(exception);

            assertTrue(
                    messages.contains(expectedMessage),
                    () -> "Motivo esperado: "
                            + expectedMessage
                            + ". Motivo encontrado: "
                            + messages
            );

            assertFalse(context.isActive());

            assertEquals(
                    0,
                    PROBE_INITIALIZATIONS.get(),
                    "Bean normal inicializado antes "
                            + "da validação de segurança."
            );
        }
    }

    private AnnotationConfigApplicationContext
    createContext(
            Map<String, Object> properties,
            String... profiles
    ) {

        PROBE_INITIALIZATIONS.set(0);

        AnnotationConfigApplicationContext context =
                new AnnotationConfigApplicationContext();

        var environment =
                context.getEnvironment();

        environment.getPropertySources()
                .remove("systemProperties");

        environment.getPropertySources()
                .remove("systemEnvironment");

        environment.setActiveProfiles(profiles);

        environment.getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "production-security-test",
                                properties
                        )
                );

        context.register(
                ProductionSecurityConfiguration.class,
                StartupProbeConfiguration.class
        );

        return context;
    }

    private Map<String, Object> validProperties() {

        Map<String, Object> properties =
                new LinkedHashMap<>();

        properties.put(
                "spring.datasource.url",
                "jdbc:postgresql://localhost:5432/spaflow_test"
        );

        properties.put(
                "spring.datasource.username",
                "spaflow_test"
        );

        properties.put(
                "spring.datasource.password",
                "synthetic-test-password"
        );

        properties.put(
                "spring.jpa.hibernate.ddl-auto",
                "validate"
        );

        properties.put(
                "spring.jpa.open-in-view",
                "false"
        );

        properties.put(
                "spring.jpa.show-sql",
                "false"
        );

        properties.put(
                "spring.flyway.enabled",
                "true"
        );

        properties.put(
                "spring.flyway.clean-disabled",
                "true"
        );

        properties.put(
                "spring.flyway.validate-on-migrate",
                "true"
        );

        properties.put(
                "spring.flyway.baseline-on-migrate",
                "false"
        );

        properties.put(
                "spring.flyway.out-of-order",
                "false"
        );

        properties.put(
                "springdoc.api-docs.enabled",
                "false"
        );

        properties.put(
                "springdoc.swagger-ui.enabled",
                "false"
        );

        properties.put(
                "management.endpoints.web.exposure.include",
                "health"
        );

        properties.put(
                "management.endpoints.jmx.exposure.exclude",
                "*"
        );

        properties.put(
                "management.endpoint.health.show-details",
                "never"
        );

        properties.put(
                "management.endpoint.health.show-components",
                "never"
        );

        properties.put(
                "server.error.include-message",
                "never"
        );

        properties.put(
                "server.error.include-binding-errors",
                "never"
        );

        properties.put(
                "server.error.include-stacktrace",
                "never"
        );

        properties.put(
                "server.error.include-exception",
                "false"
        );

        properties.put(
                "spaflow.security.jwt.issuer",
                "https://auth.spaflow.example"
        );

        properties.put(
                "spaflow.security.jwt.audience",
                "spaflow-api"
        );

        properties.put(
                "spaflow.security.jwt.key-id",
                "spaflow-production-test-1"
        );

        properties.put(
                "spaflow.security.jwt.private-key-base64",
                "synthetic-private-key"
        );

        properties.put(
                "spaflow.security.jwt.public-key-base64",
                "synthetic-public-key"
        );

        properties.put(
                "spaflow.public-booking.verification.hmac-secret-base64",
                secret(1)
        );

        properties.put(
                "spaflow.public-booking.verification.outbox-key-base64",
                secret(2)
        );

        properties.put(
                "spaflow.security.rate-limit.hmac-secret-base64",
                secret(3)
        );

        properties.put(
                "spaflow.booking.expiration.enabled",
                "true"
        );

        properties.put(
                "spaflow.security.audit.outbox.scheduler-enabled",
                "true"
        );

        properties.put(
                "spaflow.security.rate-limit.cleanup.enabled",
                "true"
        );

        properties.put(
                "SPAFLOW_BOOTSTRAP_ENABLED",
                "false"
        );

        properties.put(
                HttpSecurityPolicy.CORS_ORIGINS_PROPERTY,
                "https://app.spaflow.example"
        );

        for (String logger : new String[]{
                "root",
                "com.spaflow",
                "org.springframework.security",
                "org.springframework.security.web.csrf",
                "org.springframework.security.web.FilterChainProxy",
                "org.hibernate.SQL",
                "org.hibernate.orm.jdbc.bind",
                "org.springframework.web"
        }) {

            properties.put(
                    "logging.level." + logger,
                    "WARN"
            );
        }

        return properties;
    }

    private String secret(int seed) {

        byte[] bytes = new byte[32];

        for (int index = 0;
             index < bytes.length;
             index++) {

            bytes[index] =
                    (byte) (seed + index);
        }

        return Base64.getEncoder()
                .encodeToString(bytes);
    }

    private String exceptionMessages(
            Throwable exception
    ) {

        StringBuilder messages =
                new StringBuilder();

        Throwable current = exception;

        int depth = 0;

        while (current != null && depth < 20) {

            messages.append(
                    current.getMessage()
            ).append('\n');

            current = current.getCause();

            depth++;
        }

        return messages.toString();
    }

    @Configuration(proxyBeanMethods = false)
    static class StartupProbeConfiguration {

        @Bean
        Object productionStartupProbe() {

            PROBE_INITIALIZATIONS
                    .incrementAndGet();

            return new Object();
        }
    }
}
