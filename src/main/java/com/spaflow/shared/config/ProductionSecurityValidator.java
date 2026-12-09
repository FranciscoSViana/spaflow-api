package com.spaflow.shared.config;

import org.springframework.core.env.Environment;

import java.net.URI;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;

public final class ProductionSecurityValidator {

    private static final String OTP_HMAC =
            "spaflow.public-booking.verification.hmac-secret-base64";

    private static final String OTP_OUTBOX =
            "spaflow.public-booking.verification.outbox-key-base64";

    private static final String RATE_LIMIT_HMAC =
            "spaflow.security.rate-limit.hmac-secret-base64";

    private static final String JWT_ISSUER =
            "spaflow.security.jwt.issuer";

    private static final String JWT_KEY_ID =
            "spaflow.security.jwt.key-id";

    private static final String LEGACY_OUTBOX_KEY =
            "ZMYSbtiwok89K5aJ1VjL2KsKbb6PvxGRzVBbV4d6zMw=";

    private final Environment environment;

    public ProductionSecurityValidator(
            Environment environment
    ) {
        this.environment =
                Objects.requireNonNull(environment);
    }

    public void validate() {

        validateProfiles();
        validateDatabase();
        validateJwt();
        validateSecrets();
        validateDocumentation();
        validateActuator();
        validateFlyway();
        validateErrorExposure();
        validateSchedulers();
        validateLogging();
    }

    private void validateProfiles() {

        for (String profile : environment.getActiveProfiles()) {

            String normalized =
                    profile.toLowerCase(Locale.ROOT);

            if ("local".equals(normalized)
                    || "local-bootstrap".equals(normalized)
                    || "test".equals(normalized)
                    || "dev".equals(normalized)) {

                throw new IllegalStateException(
                        "Perfil incompatível com produção: "
                                + normalized
                );
            }
        }

        requireBoolean(
                "SPAFLOW_BOOTSTRAP_ENABLED",
                false,
                false
        );
    }

    private void validateDatabase() {

        String url = required("spring.datasource.url");

        if (!url.startsWith("jdbc:postgresql://")) {

            throw invalid("spring.datasource.url");
        }

        required("spring.datasource.username");
        required("spring.datasource.password");

        String ddlAuto = required(
                "spring.jpa.hibernate.ddl-auto"
        );

        if (!"validate".equalsIgnoreCase(ddlAuto)) {

            throw invalid(
                    "spring.jpa.hibernate.ddl-auto"
            );
        }

        requireBoolean(
                "spring.jpa.open-in-view",
                false,
                true
        );
    }

    private void validateJwt() {

        String issuer = required(JWT_ISSUER);

        URI uri;

        try {

            uri = URI.create(issuer);

        } catch (IllegalArgumentException exception) {

            throw invalid(JWT_ISSUER);
        }

        String host = uri.getHost();

        if (!"https".equalsIgnoreCase(uri.getScheme())
                || host == null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null) {

            throw invalid(JWT_ISSUER);
        }

        String normalizedHost =
                host.toLowerCase(Locale.ROOT);

        if ("localhost".equals(normalizedHost)
                || normalizedHost.endsWith(".localhost")
                || normalizedHost.endsWith(".local")
                || "127.0.0.1".equals(normalizedHost)
                || "[::1]".equals(normalizedHost)) {

            throw invalid(JWT_ISSUER);
        }

        String keyId = required(JWT_KEY_ID);

        if (keyId.toLowerCase(Locale.ROOT)
                .startsWith("spaflow-local")) {

            throw invalid(JWT_KEY_ID);
        }

        required("spaflow.security.jwt.audience");
        required("spaflow.security.jwt.private-key-base64");
        required("spaflow.security.jwt.public-key-base64");
    }

    private void validateSecrets() {

        byte[] otpHmac = null;
        byte[] outboxKey = null;
        byte[] rateLimitHmac = null;
        byte[] legacyKey = null;

        try {

            otpHmac = decodeSecret(OTP_HMAC, 32, false);

            outboxKey = decodeSecret(OTP_OUTBOX, 32, true);

            rateLimitHmac =
                    decodeSecret(RATE_LIMIT_HMAC, 32, false);

            legacyKey = Base64.getDecoder()
                    .decode(LEGACY_OUTBOX_KEY);

            if (MessageDigest.isEqual(outboxKey, legacyKey)) {

                throw invalid(OTP_OUTBOX);
            }

            rejectEqualSecrets(
                    otpHmac,
                    outboxKey,
                    OTP_HMAC,
                    OTP_OUTBOX
            );

            rejectEqualSecrets(
                    otpHmac,
                    rateLimitHmac,
                    OTP_HMAC,
                    RATE_LIMIT_HMAC
            );

            rejectEqualSecrets(
                    outboxKey,
                    rateLimitHmac,
                    OTP_OUTBOX,
                    RATE_LIMIT_HMAC
            );

        } finally {

            clear(otpHmac);
            clear(outboxKey);
            clear(rateLimitHmac);
            clear(legacyKey);
        }
    }

    private byte[] decodeSecret(
            String property,
            int minimumLength,
            boolean exactLength
    ) {

        String value = required(property);

        byte[] decoded;

        try {

            decoded = Base64.getDecoder().decode(value);

        } catch (IllegalArgumentException exception) {

            throw invalid(property);
        }

        boolean validLength = exactLength
                ? decoded.length == minimumLength
                : decoded.length >= minimumLength;

        if (!validLength || hasSingleRepeatedByte(decoded)) {

            clear(decoded);

            throw invalid(property);
        }

        return decoded;
    }

    private static boolean hasSingleRepeatedByte(
            byte[] value
    ) {

        if (value.length == 0) {

            return true;
        }

        for (int index = 1; index < value.length; index++) {

            if (value[index] != value[0]) {

                return false;
            }
        }

        return true;
    }

    private static void rejectEqualSecrets(
            byte[] first,
            byte[] second,
            String firstProperty,
            String secondProperty
    ) {

        if (MessageDigest.isEqual(first, second)) {

            throw new IllegalStateException(
                    "Secrets devem ser independentes: "
                            + firstProperty
                            + " e "
                            + secondProperty
            );
        }
    }

    private void validateDocumentation() {

        requireBoolean(
                "springdoc.api-docs.enabled",
                false,
                true
        );

        requireBoolean(
                "springdoc.swagger-ui.enabled",
                false,
                true
        );
    }

    private void validateActuator() {

        String exposure = required(
                "management.endpoints.web.exposure.include"
        );

        if (!"health".equals(exposure)) {

            throw invalid(
                    "management.endpoints.web.exposure.include"
            );
        }

        requireValue(
                "management.endpoint.health.show-details",
                "never"
        );

        requireValue(
                "management.endpoint.health.show-components",
                "never"
        );

        requireValue(
                "management.endpoints.jmx.exposure.exclude",
                "*"
        );
    }

    private void validateFlyway() {

        requireBoolean(
                "spring.flyway.enabled",
                true,
                true
        );

        requireBoolean(
                "spring.flyway.clean-disabled",
                true,
                true
        );

        requireBoolean(
                "spring.flyway.validate-on-migrate",
                true,
                true
        );

        requireBoolean(
                "spring.flyway.baseline-on-migrate",
                false,
                true
        );

        requireBoolean(
                "spring.flyway.out-of-order",
                false,
                true
        );
    }

    private void validateErrorExposure() {

        requireValue(
                "server.error.include-message",
                "never"
        );

        requireValue(
                "server.error.include-binding-errors",
                "never"
        );

        requireValue(
                "server.error.include-stacktrace",
                "never"
        );

        requireBoolean(
                "server.error.include-exception",
                false,
                true
        );
    }

    private void validateSchedulers() {

        requireBoolean(
                "spaflow.booking.expiration.enabled",
                true,
                true
        );

        requireBoolean(
                "spaflow.security.audit.outbox.scheduler-enabled",
                true,
                true
        );

        requireBoolean(
                "spaflow.security.rate-limit.cleanup.enabled",
                true,
                true
        );
    }

    private void validateLogging() {

        rejectVerboseLogging("root");

        rejectVerboseLogging(
                "org.springframework.security"
        );

        rejectVerboseLogging(
                "org.springframework.security.web.csrf"
        );

        rejectVerboseLogging(
                "org.springframework.security.web.FilterChainProxy"
        );

        rejectVerboseLogging("org.hibernate.SQL");

        rejectVerboseLogging("org.hibernate.orm.jdbc.bind");

        rejectVerboseLogging("org.springframework.web");

        rejectVerboseLogging("com.spaflow");

        requireBoolean(
                "spring.jpa.show-sql",
                false,
                true
        );
    }

    private void rejectVerboseLogging(String logger) {

        String property = "logging.level." + logger;

        String value = required(property)
                .toUpperCase(Locale.ROOT);

        if ("TRACE".equals(value)
                || "DEBUG".equals(value)) {

            throw invalid(property);
        }
    }

    private void requireBoolean(
            String property,
            boolean expected,
            boolean mandatory
    ) {

        String value = environment.getProperty(property);

        if (value == null && !mandatory) {

            return;
        }

        if (value == null
                || !Boolean.toString(expected)
                .equalsIgnoreCase(value.trim())) {

            throw invalid(property);
        }
    }

    private void requireValue(
            String property,
            String expected
    ) {

        if (!expected.equalsIgnoreCase(required(property))) {

            throw invalid(property);
        }
    }

    private String required(String property) {

        String value;

        try {

            value = environment.getProperty(property);

        } catch (IllegalArgumentException exception) {

            throw invalid(property);
        }

        if (value == null
                || value.isBlank()
                || value.contains("${")
                || "[REDACTED]".equals(value)) {

            throw invalid(property);
        }

        return value.trim();
    }

    private static IllegalStateException invalid(
            String property
    ) {

        return new IllegalStateException(
                "Configuração de produção ausente ou insegura: "
                        + property
        );
    }

    private static void clear(byte[] value) {

        if (value != null) {

            Arrays.fill(value, (byte) 0);
        }
    }
}
