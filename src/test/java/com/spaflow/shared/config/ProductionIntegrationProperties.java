package com.spaflow.shared.config;

import com.spaflow.shared.support.TestJwtKeys;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

public final class ProductionIntegrationProperties {

    public static final String JWT_ISSUER =
            "https://auth.spaflow.example";

    public static final String JWT_AUDIENCE =
            "spaflow-api";

    public static final String JWT_KEY_ID =
            "spaflow-production-integration-1";

    public static final String ALLOWED_ORIGIN =
            "https://app.spaflow.example";

    private static final SecureRandom RANDOM =
            new SecureRandom();

    private static final String OTP_HMAC_SECRET =
            generateSecret();

    private static final String OTP_OUTBOX_KEY =
            generateSecret();

    private static final String RATE_LIMIT_HMAC_SECRET =
            generateSecret();

    private ProductionIntegrationProperties() {
    }

    public static void register(
            DynamicPropertyRegistry registry,
            PostgreSQLContainer<?> postgres
    ) {

        Objects.requireNonNull(registry);
        Objects.requireNonNull(postgres);

        // Banco de dados descartável.

        registry.add(
                "DB_URL",
                postgres::getJdbcUrl
        );

        registry.add(
                "DB_USERNAME",
                postgres::getUsername
        );

        registry.add(
                "DB_PASSWORD",
                postgres::getPassword
        );

        // Flyway deve usar o mesmo banco descartavel, nunca o Neon.
        registry.add(
                "DB_MIGRATION_URL",
                postgres::getJdbcUrl
        );
        registry.add(
                "DB_MIGRATION_USERNAME",
                postgres::getUsername
        );
        registry.add(
                "DB_MIGRATION_PASSWORD",
                postgres::getPassword
        );

        // A propriedade Spring direta tem precedencia sobre o ambiente.
        registry.add(
                "spring.flyway.url",
                postgres::getJdbcUrl
        );
        registry.add(
                "spring.flyway.user",
                postgres::getUsername
        );
        registry.add(
                "spring.flyway.password",
                postgres::getPassword
        );

        // JWT.

        registry.add(
                "JWT_ISSUER",
                () -> JWT_ISSUER
        );

        registry.add(
                "JWT_AUDIENCE",
                () -> JWT_AUDIENCE
        );

        registry.add(
                "JWT_KEY_ID",
                () -> JWT_KEY_ID
        );

        registry.add(
                "JWT_PRIVATE_KEY_BASE64",
                TestJwtKeys::privateKeyBase64
        );

        registry.add(
                "JWT_PUBLIC_KEY_BASE64",
                TestJwtKeys::publicKeyBase64
        );

        // Secrets independentes.

        registry.add(
                "SPAFLOW_OTP_HMAC_SECRET_BASE64",
                () -> OTP_HMAC_SECRET
        );

        registry.add(
                "SPAFLOW_OTP_OUTBOX_KEY_BASE64",
                () -> OTP_OUTBOX_KEY
        );

        registry.add(
                "SPAFLOW_RATE_LIMIT_HMAC_SECRET_BASE64",
                () -> RATE_LIMIT_HMAC_SECRET
        );

        // Origem CORS autorizada.

        registry.add(
                HttpSecurityPolicy.CORS_ORIGINS_PROPERTY,
                () -> ALLOWED_ORIGIN
        );

        // Impedir bootstrap administrativo.

        registry.add(
                "SPAFLOW_BOOTSTRAP_ENABLED",
                () -> "false"
        );

        // Não enviar OTP para serviços externos.

        registry.add(
                "spaflow.public-booking.verification.outbox.enabled",
                () -> "false"
        );
    }

    private static String generateSecret() {

        byte[] bytes = new byte[32];

        try {

            RANDOM.nextBytes(bytes);

            return Base64.getEncoder()
                    .encodeToString(bytes);

        } finally {

            Arrays.fill(bytes, (byte) 0);
        }
    }
}
