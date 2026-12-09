package com.spaflow.shared.config;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;
import java.util.Objects;

public final class HttpSecurityPolicy {

    public static final String CORS_ORIGINS_PROPERTY =
            "spaflow.security.cors.allowed-origins";

    private static final String LOCAL_DEFAULT_ORIGIN =
            "http://localhost:4200";

    private final Environment environment;

    public HttpSecurityPolicy(Environment environment) {

        this.environment =
                Objects.requireNonNull(environment);
    }

    public boolean isProduction() {

        return environment.acceptsProfiles(
                Profiles.of("prod", "production")
        );
    }

    public List<String> allowedOrigins() {

        boolean production = isProduction();

        String configuredOrigins = production
                ? environment.getProperty(
                CORS_ORIGINS_PROPERTY
        )
                : environment.getProperty(
                CORS_ORIGINS_PROPERTY,
                LOCAL_DEFAULT_ORIGIN
        );

        return CorsOriginPolicy.validate(
                configuredOrigins,
                production
        );
    }

    public UrlBasedCorsConfigurationSource
    corsConfigurationSource() {

        CorsConfiguration configuration =
                new CorsConfiguration();

        configuration.setAllowedOrigins(
                allowedOrigins()
        );

        configuration.setAllowedMethods(
                List.of(
                        "GET",
                        "POST",
                        "PUT",
                        "PATCH",
                        "DELETE",
                        "OPTIONS"
                )
        );

        configuration.setAllowedHeaders(
                List.of(
                        "Authorization",
                        "Content-Type",
                        "Idempotency-Key",
                        "X-CSRF-TOKEN",
                        "X-XSRF-TOKEN"
                )
        );

        configuration.setExposedHeaders(
                List.of(
                        "Retry-After",
                        "Idempotency-Replayed"
                )
        );

        configuration.setAllowCredentials(true);

        configuration.setMaxAge(600L);

        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration(
                "/api/**",
                configuration
        );

        return source;
    }

    public CookieCsrfTokenRepository
    csrfTokenRepository() {

        CookieCsrfTokenRepository repository =
                CookieCsrfTokenRepository
                        .withHttpOnlyFalse();

        repository.setCookiePath("/");

        boolean production = isProduction();

        repository.setCookieCustomizer(builder -> {

            builder.sameSite("Strict");

            if (production) {
                builder.secure(true);
            }
        });

        return repository;
    }
}
