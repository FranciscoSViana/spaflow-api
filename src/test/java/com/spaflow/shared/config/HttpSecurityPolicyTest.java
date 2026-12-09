package com.spaflow.shared.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HttpSecurityPolicyTest {

    private static final String PROPERTY =
            HttpSecurityPolicy.CORS_ORIGINS_PROPERTY;

    private static final String PRODUCTION_ORIGIN =
            "https://app.spaflow.example";

    @Test
    void shouldUseLocalDefaultOrigin() {

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(
                        environment("local")
                );

        assertEquals(
                List.of("http://localhost:4200"),
                policy.allowedOrigins()
        );
    }

    @Test
    void shouldPreserveDefaultOriginWithoutActiveProfile() {

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(
                        new MockEnvironment()
                );

        assertEquals(
                List.of("http://localhost:4200"),
                policy.allowedOrigins()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "production"})
    void shouldRequireExplicitProductionOrigins(
            String profile
    ) {

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(
                        environment(profile)
                );

        assertThrows(
                IllegalStateException.class,
                policy::corsConfigurationSource
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "production"})
    void shouldAcceptExplicitProductionOrigin(
            String profile
    ) {

        MockEnvironment environment =
                environment(profile);

        environment.setProperty(
                PROPERTY,
                PRODUCTION_ORIGIN
        );

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(environment);

        assertEquals(
                List.of(PRODUCTION_ORIGIN),
                policy.allowedOrigins()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "*",
            "https://*.spaflow.example",
            "http://localhost:4200",
            "http://app.spaflow.example",
            "https://localhost",
            "https://app.spaflow.example/path",
            "null"
    })
    void shouldRejectUnsafeProductionOrigins(
            String origin
    ) {

        MockEnvironment environment =
                environment("prod");

        environment.setProperty(
                PROPERTY,
                origin
        );

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(environment);

        assertThrows(
                IllegalStateException.class,
                policy::corsConfigurationSource
        );
    }

    @Test
    void shouldSupportMultipleProductionOrigins() {

        MockEnvironment environment =
                environment("prod");

        environment.setProperty(
                PROPERTY,
                PRODUCTION_ORIGIN
                        + ",https://admin.spaflow.example"
        );

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(environment);

        assertEquals(
                List.of(
                        PRODUCTION_ORIGIN,
                        "https://admin.spaflow.example"
                ),
                policy.allowedOrigins()
        );
    }

    @Test
    void shouldAllowCredentialsForExplicitOrigins() {

        CorsConfiguration configuration =
                productionConfiguration();

        assertEquals(
                Boolean.TRUE,
                configuration.getAllowCredentials()
        );

        assertEquals(
                PRODUCTION_ORIGIN,
                configuration.checkOrigin(
                        PRODUCTION_ORIGIN
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://evil.example",
            "http://app.spaflow.example",
            "https://app.spaflow.example.evil.example",
            "http://localhost:4200",
            "null"
    })
    void shouldRejectUnlistedOrigins(
            String origin
    ) {

        assertNull(
                productionConfiguration()
                        .checkOrigin(origin)
        );
    }

    @Test
    void shouldPreserveAllowedHttpMethods() {

        assertEquals(
                List.of(
                        "GET",
                        "POST",
                        "PUT",
                        "PATCH",
                        "DELETE",
                        "OPTIONS"
                ),
                productionConfiguration()
                        .getAllowedMethods()
        );
    }

    @Test
    void shouldPreserveAllowedRequestHeaders() {

        assertEquals(
                List.of(
                        "Authorization",
                        "Content-Type",
                        "Idempotency-Key",
                        "X-CSRF-TOKEN",
                        "X-XSRF-TOKEN"
                ),
                productionConfiguration()
                        .getAllowedHeaders()
        );
    }

    @Test
    void shouldPreserveExposedResponseHeaders() {

        assertEquals(
                List.of(
                        "Retry-After",
                        "Idempotency-Replayed"
                ),
                productionConfiguration()
                        .getExposedHeaders()
        );
    }

    @Test
    void shouldLimitPreflightCache() {

        assertEquals(
                600L,
                productionConfiguration()
                        .getMaxAge()
        );
    }

    @Test
    void shouldNotConfigureCorsForActuator() {

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(
                        environment("local")
                );

        MockHttpServletRequest request =
                request("/actuator/health");

        assertNull(
                policy.corsConfigurationSource()
                        .getCorsConfiguration(request)
        );
    }

    @Test
    void shouldNotConfigureCorsForSwagger() {

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(
                        environment("local")
                );

        MockHttpServletRequest request =
                request("/v3/api-docs");

        assertNull(
                policy.corsConfigurationSource()
                        .getCorsConfiguration(request)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "production"})
    void shouldForceSecureCsrfCookie(
            String profile
    ) {

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(
                        environment(profile)
                );

        MockHttpServletRequest request =
                request("/api/v1/auth/csrf");

        request.setSecure(false);

        MockHttpServletResponse response =
                new MockHttpServletResponse();

        var repository =
                policy.csrfTokenRepository();

        repository.saveToken(
                repository.generateToken(request),
                request,
                response
        );

        var cookie =
                response.getCookie("XSRF-TOKEN");

        assertNotNull(cookie);
        assertTrue(cookie.getSecure());
        assertFalse(cookie.isHttpOnly());
        assertEquals("/", cookie.getPath());
        assertNull(cookie.getDomain());

        assertEquals(
                "Strict",
                cookie.getAttribute("SameSite")
        );
    }

    @Test
    void shouldAllowLocalCsrfCookieOverHttp() {

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(
                        environment("local")
                );

        MockHttpServletRequest request =
                request("/api/v1/auth/csrf");

        request.setSecure(false);

        MockHttpServletResponse response =
                new MockHttpServletResponse();

        var repository =
                policy.csrfTokenRepository();

        repository.saveToken(
                repository.generateToken(request),
                request,
                response
        );

        var cookie =
                response.getCookie("XSRF-TOKEN");

        assertNotNull(cookie);
        assertFalse(cookie.getSecure());
        assertFalse(cookie.isHttpOnly());

        assertEquals(
                "Strict",
                cookie.getAttribute("SameSite")
        );
    }

    @Test
    void shouldPreserveSecureCookieForLocalHttps() {

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(
                        environment("local")
                );

        MockHttpServletRequest request =
                request("/api/v1/auth/csrf");

        request.setSecure(true);

        MockHttpServletResponse response =
                new MockHttpServletResponse();

        var repository =
                policy.csrfTokenRepository();

        repository.saveToken(
                repository.generateToken(request),
                request,
                response
        );

        var cookie =
                response.getCookie("XSRF-TOKEN");

        assertNotNull(cookie);
        assertTrue(cookie.getSecure());
    }

    private CorsConfiguration
    productionConfiguration() {

        MockEnvironment environment =
                environment("prod");

        environment.setProperty(
                PROPERTY,
                PRODUCTION_ORIGIN
        );

        HttpSecurityPolicy policy =
                new HttpSecurityPolicy(environment);

        CorsConfiguration configuration =
                policy.corsConfigurationSource()
                        .getCorsConfiguration(
                                request("/api/v1/auth/csrf")
                        );

        assertNotNull(configuration);

        return configuration;
    }

    private MockEnvironment environment(
            String profile
    ) {

        MockEnvironment environment =
                new MockEnvironment();

        environment.setActiveProfiles(profile);

        return environment;
    }

    private MockHttpServletRequest request(
            String path
    ) {

        MockHttpServletRequest request =
                new MockHttpServletRequest(
                        "GET",
                        path
                );

        ServletRequestPathUtils.parseAndCache(
                request
        );

        return request;
    }
}
